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
    private static final long CACHE_BYTES=64L*1024*1024;
    private static volatile android.graphics.Bitmap playing;
    private static int playingNumber;
    private static final Map<String,String> sources=Collections.synchronizedMap(new LinkedHashMap<>());
    /** What the page itself showed, for when the large cover does not exist. */
    private static final Map<String,String> smaller=new ConcurrentHashMap<>();
    private static final long PRUNE_INTERVAL_MS=10*60_000L;
    // Every cover of a playlist is fetched before its rows are shown, so allow a
    // long list plus the host's own requests to wait here.
    private static final ThreadPoolExecutor workers=new ThreadPoolExecutor(6,6,20,TimeUnit.SECONDS,new LinkedBlockingQueue<>(12_000));
    static { workers.allowCoreThreadTimeOut(true); }
    // The host and the page loader share one download per cover.
    private static final Map<String,CompletableFuture<byte[]>> active=new HashMap<>();
    private static long nextPrune=android.os.SystemClock.elapsedRealtime()+60_000L;
    private static boolean allowedArtwork(String url) {
        if(url==null||url.length()>1200)return false;
        URI uri;
        try{uri=new URI(url);}catch(URISyntaxException error){return false;}
        String host=uri.getHost();
        if(host==null)return false;
        host=host.toLowerCase(Locale.ROOT);
        return "https".equals(uri.getScheme())&&uri.getRawUserInfo()==null&&
            (uri.getPort()==-1||uri.getPort()==443)&&
            (host.matches("(i|mosaic|newjams-images|dailymix-images|daily-mix|charts-images)\\.scdn\\.co")||
             host.matches("(image-cdn-ak|image-cdn-fa|wrapped-images|seed-mix-image|daylist|thisis-images|blend-playlist-covers|mixed-media-images|pickasso)\\.spotifycdn\\.com")||
             host.equals("misc.scdn.co")&&uri.getPath()!=null&&uri.getPath().matches("/liked-songs/liked-songs-[0-9]+\\.png"));
    }
    // The size is part of a cover's address: 64 pixels in a library row, 640 on a tile.
    private static final String[][] SIZES={
        {"ab67616d0000","b273"},{"ab6761610000","e5eb"},
        {"ab67706c0000","bebb"},{"ab67706f0000","0003","0004"}};
    /** The same cover, large enough for a tile. */
    static String large(String url) {
        for(String[] size:SIZES){
            java.util.regex.Matcher cover=java.util.regex.Pattern.compile("(https://[^/]+/image/"+size[0]+")([0-9a-f]{4})([0-9a-f]+)").matcher(url);
            if(cover.matches())return Arrays.asList(size).subList(1,size.length).contains(cover.group(2))?url:cover.group(1)+size[1]+cover.group(3);
        }
        return url.replaceFirst("^(https://mosaic\\.scdn\\.co/)(60|300)/","$1640/")
            .replaceFirst("^(https://misc\\.scdn\\.co/liked-songs/liked-songs-)(64|300)\\.png$","$1640.png");
    }
    /** The cover of the song that plays, for car screens that want an address and not a picture. */
    static synchronized Uri playing(android.graphics.Bitmap cover) {
        if(cover!=playing){playing=cover;playingNumber++;}
        return Uri.parse("content://"+AUTHORITY+"/playing-"+playingNumber);
    }
    static Uri register(String url) { return register(url,false); }
    static Uri register(String url,boolean tile) {
        if(!allowedArtwork(url))return null;
        String wanted=tile?large(url):url;
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(wanted.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder id=new StringBuilder();for(byte b:digest)id.append(String.format(Locale.ROOT,"%02x",b&255));
            String key=id.toString();
            synchronized(sources) {
                sources.put(key,wanted);
                if(wanted.equals(url))smaller.remove(key);else smaller.put(key,url);
                if(sources.size()>12_000){String oldest=sources.keySet().iterator().next();sources.remove(oldest);smaller.remove(oldest);}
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
            !uri.getLastPathSegment().matches("[a-f0-9]{64}|playing-[0-9]{1,9}"))throw new FileNotFoundException();
        int uid=Binder.getCallingUid();
        String caller=getCallingPackage();
        if(uid!=Process.myUid() && uid!=Process.SYSTEM_UID && !trusted(context,caller,uid))
            throw new FileNotFoundException();
        String key=uri.getLastPathSegment();
        if(key.startsWith("playing-"))return playingCover();
        String url=sources.get(key);
        if(url==null)throw new FileNotFoundException();
        File file=cached(context,key);
        try {
            if(file.isFile() && file.length()>0) {
                // Marks the cover as recently used; no need to write it for every row shown.
                long now=System.currentTimeMillis();
                if(now-file.lastModified()>600_000L)file.setLastModified(now);
                return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);}
            ParcelFileDescriptor[] pipe=ParcelFileDescriptor.createPipe();
            try {
                fetch(context,key,url).whenCompleteAsync((bytes,error)->{
                    try(ParcelFileDescriptor.AutoCloseOutputStream output=new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                        if(bytes!=null)output.write(bytes);
                    } catch(Exception ignored){}
                },PIPES);
            } catch(RejectedExecutionException error){pipe[0].close();pipe[1].close();throw new FileNotFoundException("Artwork busy");}
            return pipe[0];
        } catch(IOException error){throw new FileNotFoundException("Artwork unavailable");}
    }
    private static ParcelFileDescriptor playingCover() throws FileNotFoundException {
        android.graphics.Bitmap cover=playing;
        if(cover==null)throw new FileNotFoundException();
        try {
            ParcelFileDescriptor[] pipe=ParcelFileDescriptor.createPipe();
            PIPES.execute(()->{
                try(ParcelFileDescriptor.AutoCloseOutputStream output=new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                    cover.compress(android.graphics.Bitmap.CompressFormat.JPEG,92,output);
                } catch(Exception ignored){}
            });
            return pipe[0];
        } catch(IOException error){throw new FileNotFoundException("Artwork unavailable");}
    }
    // Pipe writes can block on a slow reader and must not hold up downloads.
    private static final Executor PIPES=Executors.newCachedThreadPool();

    // The host opens a cover for every row it draws; avoid repeating the package
    // lookups each time. Only approvals are kept, and only briefly.
    private static final Map<String,Long> approved=new ConcurrentHashMap<>();
    private static boolean trusted(Context context,String caller,int uid) {
        String key=uid+":"+caller;
        long now=android.os.SystemClock.elapsedRealtime();
        Long until=approved.get(key);
        if(until!=null&&now<until)return true;
        approved.remove(key);
        if(!CarMediaService.trustedCaller(context,caller,uid))return false;
        approved.put(key,now+60_000L);
        return true;
    }

    private static File cached(Context context,String key) {
        return new File(new File(context.getCacheDir(),"car-art"),key);
    }

    /** Joins an existing download. Throws RejectedExecutionException when the queue is full. */
    private static CompletableFuture<byte[]> fetch(Context context,String key,String url) {
        CompletableFuture<byte[]> result;
        synchronized(active) {
            result=active.get(key);
            if(result!=null)return result;
            CompletableFuture<byte[]> started=new CompletableFuture<>();
            workers.execute(()->{
                byte[] bytes=null;
                try {
                    try{bytes=download(url);}catch(IOException ignored){}
                    String shown=smaller.get(key);
                    if(bytes==null&&shown!=null)bytes=download(shown);
                    if(bytes!=null)store(cached(context,key),bytes);
                } catch(Exception ignored) {
                } finally {
                    synchronized(active){active.remove(key);}
                    started.complete(bytes);
                }
                pruneOccasionally(new File(context.getCacheDir(),"car-art"));
            });
            active.put(key,started);
            return started;
        }
    }

    private static void store(File file,byte[] bytes) throws IOException {
        File dir=file.getParentFile();
        dir.mkdirs();
        File partial=File.createTempFile("art-",".tmp",dir);
        try(FileOutputStream cache=new FileOutputStream(partial)){cache.write(bytes);}
        if(!partial.renameTo(file))partial.delete();
    }

    /** Put covers on disk before their rows are shown. Always calls back once on
     * the handler, at the latest after the timeout; late covers keep loading. */
    static void prefetch(Context context,Collection<Uri> uris,long timeoutMs,android.os.Handler handler,Runnable done) {
        Set<Uri> unique=new LinkedHashSet<>(uris);
        unique.remove(null);
        java.util.concurrent.atomic.AtomicBoolean finished=new java.util.concurrent.atomic.AtomicBoolean();
        Runnable finish=()->{if(finished.compareAndSet(false,true))done.run();};
        PIPES.execute(()->{
            List<CompletableFuture<byte[]>> downloads=new ArrayList<>();
            for(Uri uri:unique) {
                if(!AUTHORITY.equals(uri.getAuthority())||uri.getLastPathSegment()==null)continue;
                String key=uri.getLastPathSegment(),url=sources.get(key);
                if(url==null||cached(context,key).length()>0)continue;
                try{downloads.add(fetch(context,key,url));}
                catch(RejectedExecutionException busy){break;}
            }
            CompletableFuture.allOf(downloads.toArray(new CompletableFuture[0]))
                .whenComplete((ignored,error)->handler.post(finish));
        });
        handler.postDelayed(finish,timeoutMs);
    }

    private static byte[] download(String address) throws IOException {
        for(int hops=0;hops<=2&&allowedArtwork(address);hops++){
            URL url=new URL(address);
            HttpURLConnection conn=(HttpURLConnection)url.openConnection();
            conn.setConnectTimeout(2500);conn.setReadTimeout(3000);conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("Accept","image/webp,image/png,image/jpeg,image/*;q=0.8");
            try {
                int status=conn.getResponseCode();
                if(status==301||status==302||status==303||status==307||status==308){
                    String location=conn.getHeaderField("Location");
                    if(location==null)return null;
                    address=new URL(url,location).toExternalForm();
                    continue;
                }
                String type=conn.getContentType();
                if(status!=200||type==null||conn.getContentLengthLong()>MAX_BYTES)return null;
                type=type.split(";",2)[0].trim().toLowerCase(Locale.ROOT);
                if(!type.startsWith("image/")&&!type.equals("application/octet-stream"))return null;
                try(InputStream in=conn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] buffer=new byte[8192];int n;
                    while((n=in.read(buffer))!=-1){if(out.size()+n>MAX_BYTES)return null;out.write(buffer,0,n);}
                    byte[] image=out.toByteArray();
                    android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();
                    bounds.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeByteArray(image,0,image.length,bounds);
                    return bounds.outWidth>0&&bounds.outHeight>0&&bounds.outWidth<=4096&&bounds.outHeight<=4096?image:null;
                }
            }finally{conn.disconnect();}
        }
        return null;
    }
    // Listing the cache costs more as it grows, so never do it per download.
    private static void pruneOccasionally(File dir) {
        synchronized(CarArtworkProvider.class) {
            long now=android.os.SystemClock.elapsedRealtime();
            if(now<nextPrune)return;
            nextPrune=now+PRUNE_INTERVAL_MS;
        }
        prune(dir);
    }
    private record CachedFile(File file,long modified,long length) {}
    private static void prune(File dir) {
        File[] files=dir.listFiles(f->f.getName().matches("[a-f0-9]{64}"));
        if(files==null)return;
        List<CachedFile> entries=new ArrayList<>(files.length);
        long bytes=0;
        for(File f:files){CachedFile entry=new CachedFile(f,f.lastModified(),f.length());entries.add(entry);bytes+=entry.length();}
        if(bytes<=CACHE_BYTES)return;
        entries.sort(Comparator.comparingLong(CachedFile::modified));
        for(CachedFile entry:entries){if(bytes<=CACHE_BYTES)break;if(entry.file().delete())bytes-=entry.length();}
    }
}
