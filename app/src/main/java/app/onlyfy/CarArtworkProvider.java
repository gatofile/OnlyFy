package app.onlyfy;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Only registered public Spotify CDN imagery is exposed. Never use cookies,
 * credentials, arbitrary URLs or main-thread network requests. */
public final class CarArtworkProvider extends ContentProvider {
    private static final String AUTHORITY="app.onlyfi.carart";
    private static final int MAX_BYTES=2*1024*1024;
    private static final Map<String,String> sources=Collections.synchronizedMap(new LinkedHashMap<>());
    private static final ExecutorService workers=new ThreadPoolExecutor(2,3,20,TimeUnit.SECONDS,new ArrayBlockingQueue<>(64));
    static Uri register(String url) {
        if(url==null || url.length()>1200) return null;
        Uri uri=Uri.parse(url);
        String host=uri.getHost();
        if(!"https".equals(uri.getScheme()) || host==null || uri.getUserInfo()!=null ||
            (uri.getPort()!=-1 && uri.getPort()!=443) ||
            !(host.equals("i.scdn.co")||host.equals("mosaic.scdn.co")||host.equals("image-cdn-ak.spotifycdn.com")||
              host.equals("image-cdn-fa.spotifycdn.com")||host.equals("wrapped-images.spotifycdn.com")||
              host.matches("(newjams-images|dailymix-images|daily-mix|charts-images)\\.scdn\\.co")||
              host.matches("(seed-mix-image|daylist|thisis-images|blend-playlist-covers|mixed-media-images)\\.spotifycdn\\.com")||
              (host.equals("misc.scdn.co")&&uri.getPath()!=null&&uri.getPath().matches("/liked-songs/liked-songs-[0-9]+\\.png")))) return null;
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(url.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder id=new StringBuilder();for(byte b:digest)id.append(String.format(Locale.ROOT,"%02x",b&255));
            String key=id.toString();
            synchronized(sources) {
                sources.put(key,url);
                if(sources.size()>1500)sources.remove(sources.keySet().iterator().next());
            }
            return Uri.parse("content://"+AUTHORITY+"/"+key);
        } catch(Exception ignored) {return null;}
    }
    /** Decode a small thumbnail in our own process so hosts that cannot load
     * the provider URI still receive a real artwork bitmap. Call off the UI thread. */
    static android.graphics.Bitmap thumbnail(Context context,Uri uri) {
        if(uri==null||!"content".equals(uri.getScheme())||!AUTHORITY.equals(uri.getAuthority())||
            uri.getPathSegments().size()!=1||!sources.containsKey(uri.getLastPathSegment()))return null;
        try(InputStream in=context.getContentResolver().openInputStream(uri);
            ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            if(in==null)return null;
            byte[] buffer=new byte[8192];int n;
            while((n=in.read(buffer))!=-1){if(out.size()+n>MAX_BYTES)return null;out.write(buffer,0,n);}
            byte[] bytes=out.toByteArray();
            android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();
            options.inJustDecodeBounds=true;
            android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
            if(options.outWidth<=0||options.outHeight<=0||options.outWidth>4096||options.outHeight>4096)return null;
            options.inJustDecodeBounds=false;options.inSampleSize=1;
            while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>192)options.inSampleSize*=2;
            android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
            if(bitmap==null)return null;
            float scale=Math.min(1f,80f/Math.max(bitmap.getWidth(),bitmap.getHeight()));
            return android.graphics.Bitmap.createScaledBitmap(bitmap,Math.max(1,Math.round(bitmap.getWidth()*scale)),Math.max(1,Math.round(bitmap.getHeight()*scale)),true);
        } catch(Exception ignored){return null;}
    }
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri uri){return "image/*";}
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort){return null;}
    @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String selection,String[] args){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues values,String selection,String[] args){throw new UnsupportedOperationException();}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        Context context=getContext();
        if(context==null || !"r".equals(mode) || !AUTHORITY.equals(uri.getAuthority()) ||
            uri.getPathSegments().size()!=1 || uri.getLastPathSegment()==null ||
            !uri.getLastPathSegment().matches("[a-f0-9]{64}"))throw new FileNotFoundException();
        int uid=Binder.getCallingUid();
        String caller=getCallingPackage();
        if(uid!=Process.myUid() && uid!=Process.SYSTEM_UID && !CarMediaService.trustedCaller(context,caller,uid))
            throw new FileNotFoundException();
        String key=uri.getLastPathSegment(),url=sources.get(key);
        if(url==null)throw new FileNotFoundException();
        File dir=new File(context.getCacheDir(),"car-art"),file=new File(dir,key);
        try {
            if(file.isFile() && file.length()>0) {file.setLastModified(System.currentTimeMillis());return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);}
            ParcelFileDescriptor[] pipe=ParcelFileDescriptor.createPipe();
            try {
                workers.execute(()->{
                    try(ParcelFileDescriptor.AutoCloseOutputStream output=new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                        byte[] bytes=download(url);
                        if(bytes!=null) {
                            dir.mkdirs();
                            File partial=File.createTempFile("art-",".tmp",dir);
                            try(FileOutputStream cache=new FileOutputStream(partial)){cache.write(bytes);}
                            if(!partial.renameTo(file))partial.delete();
                            output.write(bytes);
                            prune(dir);
                        }
                    } catch(Exception ignored){}
                });
            } catch(RejectedExecutionException error){pipe[0].close();pipe[1].close();throw new FileNotFoundException("Artwork busy");}
            return pipe[0];
        } catch(IOException error){throw new FileNotFoundException("Artwork unavailable");}
    }
    private static byte[] download(String url) throws IOException {
        HttpURLConnection conn=(HttpURLConnection)new URL(url).openConnection();
        conn.setConnectTimeout(2500);conn.setReadTimeout(3000);conn.setInstanceFollowRedirects(false);
        try {
            if(conn.getResponseCode()!=200 || conn.getContentType()==null ||
                !conn.getContentType().toLowerCase(Locale.ROOT).startsWith("image/") || conn.getContentLengthLong()>MAX_BYTES)return null;
            try(InputStream in=conn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1){if(out.size()+n>MAX_BYTES)return null;out.write(buffer,0,n);}
                byte[] image=out.toByteArray();
                android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();
                bounds.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeByteArray(image,0,image.length,bounds);
                return bounds.outWidth>0&&bounds.outHeight>0&&bounds.outWidth<=4096&&bounds.outHeight<=4096?image:null;
            }
        }finally{conn.disconnect();}
    }
    private static synchronized void prune(File dir) {
        File[] files=dir.listFiles(f->f.isFile()&&f.getName().matches("[a-f0-9]{64}"));
        if(files==null)return;Arrays.sort(files,Comparator.comparingLong(File::lastModified));
        long bytes=0;for(File f:files)bytes+=f.length();
        for(File f:files){if(bytes<=24L*1024*1024)break;long length=f.length();if(f.delete())bytes-=length;}
    }
}
