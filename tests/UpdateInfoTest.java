package app.onlyfy;

public final class UpdateInfoTest {
    private static final String PKG="app.onlyfi", REPO="OnlyFy", VERSION="1.1.0";
    private static final String URL="https://github.com/gatofile/"+REPO+"/releases/download/v"+VERSION+"/"+REPO+"-"+VERSION+".apk";
    private static final String SHA="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
    private static int cases;
    private static UpdateInfo validate(long installed, long code, String version, String url, String pkg) throws Exception {
        cases++;
        return UpdateInfo.validate(pkg,REPO,PKG,installed,code,version,url,SHA);
    }
    private static void reject(long code,String name,String url,String pkg) throws Exception {
        try { validate(1,code,name,url,pkg); throw new AssertionError("Accepted invalid release: "+url); }
        catch(java.io.IOException expected) { }
    }
    private static void checkResume() throws Exception {
        byte[] file=new byte[300_000];
        new java.util.Random(1).nextBytes(file);
        StringBuilder sha=new StringBuilder();
        for (byte b:java.security.MessageDigest.getInstance("SHA-256").digest(file)) sha.append(String.format("%02x",b));
        java.io.File part=java.io.File.createTempFile("onlyfy",".part");
        java.util.List<Long> asked=new java.util.ArrayList<>();
        // The connection drops after every 100 kB; each try asks only for the rest.
        UpdateDownload.Source drops=from->{
            asked.add(from);
            int start=(int)from, end=Math.min(file.length,start+100_000);
            return new UpdateDownload.Answer(new java.io.ByteArrayInputStream(file,start,end-start),file.length-start,
                from>0 ? "bytes "+from+"-"+(file.length-1)+"/"+file.length : null,()->{});
        };
        java.util.List<Integer> shown=new java.util.ArrayList<>();
        UpdateDownload.resume(part,sha.toString(),drops,shown::add,1);
        same(part,file);
        if (!asked.equals(java.util.List.of(0L,100_000L,200_000L)) || shown.get(shown.size()-1)!=100)
            throw new AssertionError("Did not go on from what was saved: "+asked+" "+shown);
        // All there already: nothing is asked for.
        asked.clear();
        UpdateDownload.resume(part,sha.toString(),drops,p->{},1);
        if (!asked.isEmpty()) throw new AssertionError("Downloaded a finished file again");
        // A server that sends everything again, and a saved part of another file.
        UpdateDownload.Source whole=from->new UpdateDownload.Answer(new java.io.ByteArrayInputStream(file),file.length,null,()->{});
        java.nio.file.Files.write(part.toPath(),new byte[5000]);
        UpdateDownload.resume(part,sha.toString(),whole,p->{},1);
        same(part,file);
        java.nio.file.Files.write(part.toPath(),new byte[5000]);
        UpdateDownload.resume(part,sha.toString(),drops,p->{},1);
        same(part,file);
        java.nio.file.Files.write(part.toPath(),new byte[5000]);
        UpdateDownload.resume(part,sha.toString(),from->{ if (from>0) throw new UpdateDownload.StartOver(); return whole.open(0); },p->{},1);
        same(part,file);
        // No connection at all: what is saved stays for the next time.
        java.nio.file.Files.write(part.toPath(),java.util.Arrays.copyOf(file,7000));
        int[] tries={0};
        try {
            UpdateDownload.resume(part,sha.toString(),from->{ tries[0]++; throw new java.net.UnknownHostException(); },p->{},1);
            throw new AssertionError();
        } catch (java.net.UnknownHostException expected) {}
        if (tries[0]!=5 || part.length()!=7000) throw new AssertionError("Lost the saved part");
        // A wrong file is never accepted, nor kept.
        try {
            UpdateDownload.resume(part,"0".repeat(64),whole,p->{},1);
            throw new AssertionError();
        } catch (UpdateDownload.StartOver expected) {}
        if (part.exists()) throw new AssertionError("Kept a wrong file");
    }

    private static void same(java.io.File part, byte[] file) throws java.io.IOException {
        if (!java.util.Arrays.equals(java.nio.file.Files.readAllBytes(part.toPath()),file)) throw new AssertionError("Damaged download");
    }

    public static void main(String[] args) throws Exception {
        // Versions with a date, offered to the last stable and the last beta with the old numbering.
        for (long installed : new long[]{159,166}) for (String dated : new String[]{"1.6.20261223.000","1.6.20261224.001b"}) {
            UpdateInfo offer=validate(installed,167,dated,"https://github.com/gatofile/OnlyFy/releases/download/v"+dated+"/OnlyFy-"+dated+".apk",PKG);
            if (offer==null || !dated.equals(offer.versionName)) throw new AssertionError("A dated version was not offered: "+dated);
        }
        // A stable release with the number of its beta: offered to the beta before it and to the last stable, with beta updates on or off.
        String dayStable="1.6.20261225.011", stableUrl="https://github.com/gatofile/OnlyFy/releases/download/v"+dayStable+"/OnlyFy-"+dayStable+".apk";
        UpdateInfo lastBeta=validate(167,196,dayStable+"b",stableUrl.replace(dayStable,dayStable+"b"),PKG).asPrerelease();
        for (long installed : new long[]{167,196}) for (boolean beta : new boolean[]{true,false}) {
            UpdateInfo offer=UpdateInfo.newest(validate(installed,197,dayStable,stableUrl,PKG),lastBeta,beta);
            if (offer==null || !dayStable.equals(offer.versionName) || offer.prerelease) throw new AssertionError("The stable release was not offered to "+installed);
        }
        if(validate(1,2,VERSION,URL,PKG)==null)throw new AssertionError("New release was ignored");
        if(validate(2,2,VERSION,URL,PKG)!=null)throw new AssertionError("Equal version prompted");
        if(validate(3,2,VERSION,URL,PKG)!=null)throw new AssertionError("Downgrade prompted");
        String fourPart = "1.3.0.3";
        if (validate(15,17,fourPart,URL.replace(VERSION,fourPart),PKG)==null)
            throw new AssertionError("Four-part release was ignored");
        reject(17,"1.3.0.3.4",URL.replace(VERSION,"1.3.0.3.4"),PKG);
        reject(17,fourPart,URL,PKG);
        reject(2,VERSION,URL.replace("https:","http:"),PKG);
        reject(2,VERSION,URL.replace("github.com","github.com.evil.example"),PKG);
        reject(2,VERSION,URL.replace("gatofile","other-owner"),PKG);
        reject(2,VERSION,URL.replace("/"+REPO+"/","/OtherApp/"),PKG);
        reject(2,VERSION,URL+"?download=1",PKG);
        reject(2,VERSION,URL+"#fragment",PKG);
        reject(2,VERSION,URL.replace("github.com","name@github.com"),PKG);
        reject(2,VERSION,URL.replace("github.com","github.com:443"),PKG);
        reject(2,VERSION,URL.replace(".apk",".zip"),PKG);
        reject(2,VERSION,URL.replace("/v"+VERSION+"/","/v0.0.1/"),PKG);
        reject(2,"New version\nDownload now",URL,PKG);
        reject(0,VERSION,URL,PKG);
        reject(Long.MAX_VALUE,VERSION,URL,PKG);
        reject(2,VERSION,URL,"app.different");
        String current="1.3.0.4";
        if(validate(17,18,current,URL.replace(VERSION,current),PKG)==null)
            throw new AssertionError("1.3.0.3 update was ignored");
        String betaName="1.4.1b";
        UpdateInfo beta=validate(51,53,betaName,URL.replace(VERSION,betaName),PKG).asPrerelease();
        UpdateInfo stable=validate(51,52,"1.4.1",URL.replace(VERSION,"1.4.1"),PKG);
        if (!beta.prerelease || stable.prerelease ||
            UpdateInfo.newest(stable,beta,true)!=beta ||
            UpdateInfo.newest(stable,beta,false)!=stable ||
            UpdateInfo.newest(null,beta,false)!=null ||
            UpdateInfo.newest(beta,stable,true)!=beta) throw new AssertionError("Beta selection failed");
        if (validate(53,53,betaName,URL.replace(VERSION,betaName),PKG)!=null)
            throw new AssertionError("Installed beta prompted again");
        UpdateInfo carBeta=validate(53,54,"1.4.1.01b",URL.replace(VERSION,"1.4.1.01b"),PKG).asPrerelease();
        if(UpdateInfo.newest(stable,carBeta,true)!=carBeta || UpdateInfo.newest(stable,carBeta,false)!=stable)
            throw new AssertionError("New car beta is not opt-in");
        UpdateInfo modesBeta=validate(54,55,"1.4.1.02b",URL.replace(VERSION,"1.4.1.02b"),PKG).asPrerelease();
        if(UpdateInfo.newest(carBeta,modesBeta,true)!=modesBeta || UpdateInfo.newest(stable,modesBeta,false)!=stable)
            throw new AssertionError("Latest beta must remain opt-in");
        UpdateInfo templateBeta=validate(55,56,"1.4.1.03b",URL.replace(VERSION,"1.4.1.03b"),PKG).asPrerelease();
        UpdateInfo stableCar=validate(56,57,"1.5.00",URL.replace(VERSION,"1.5.00"),PKG);
        if (stableCar==null || UpdateInfo.newest(stableCar,templateBeta,true)!=stableCar ||
            UpdateInfo.newest(stableCar,templateBeta,false)!=stableCar ||
            validate(57,56,"1.4.1.03b",URL.replace(VERSION,"1.4.1.03b"),PKG)!=null ||
            validate(55,57,"1.5.00",URL.replace(VERSION,"1.5.00"),PKG)==null)
            throw new AssertionError("Stable rollback must upgrade both betas and never downgrade");
        reject(54,betaName,URL.replace(VERSION,"1.4.1c"),PKG);
        reject(54,"1.4.1b/../../evil",URL,PKG);
        // The small file: only for phones that run ARM64, and only from this same release.
        String small=URL.replace(".apk","-arm64.apk"), smallSha="1".repeat(64);
        UpdateInfo normal=validate(1,2,VERSION,URL,PKG).withNotes(" New\u0007 things\r\nMore ");
        UpdateInfo slim=normal.withArm64(REPO,small,smallSha);
        if (!small.equals(slim.apkUrl) || !smallSha.equals(slim.sha256) || slim.versionCode!=2 ||
            !"New  things\nMore".equals(slim.notes) || !slim.asPrerelease().apkUrl.equals(small) ||
            !slim.asPrerelease().notes.equals(slim.notes)) throw new AssertionError("The small file was not used");
        if (validate(1,2,VERSION,small,PKG)==null) throw new AssertionError("A saved offer for the small file was lost");
        String[][] unusable={{"",""},{null,null},{small,""},{small,"g".repeat(64)},{"",smallSha},{URL,smallSha},
            {small.replace("https:","http:"),smallSha},{small.replace("gatofile","other-owner"),smallSha},
            {small.replace("github.com","github.com.evil.example"),smallSha},{small+"?x=1",smallSha},
            {small.replace("/v"+VERSION+"/","/v0.0.1/"),smallSha},{small.replace("arm64","armv7"),smallSha},{"not a url",smallSha}};
        for (String[] file:unusable) {
            cases++;
            if (normal.withArm64(REPO,file[0],file[1])!=normal) throw new AssertionError("Used an untrusted small file: "+file[0]);
        }
        if (!UpdateInfo.runsArm64(new String[]{"arm64-v8a","armeabi-v7a"}) || UpdateInfo.runsArm64(new String[]{"armeabi-v7a"}) ||
            UpdateInfo.runsArm64(new String[]{"x86_64","arm64-v8a"}) || UpdateInfo.runsArm64(new String[0]) || UpdateInfo.runsArm64(null))
            throw new AssertionError("Wrong phones get the small file");
        if (normal.withNotes(null).notes.length()!=0 || normal.withNotes("a".repeat(9000)).notes.length()>1501)
            throw new AssertionError("Notes are not limited");
        for (String invalid:new String[]{null, "", "a".repeat(63), "g".repeat(64)}) {
            cases++;
            try { UpdateInfo.validate(PKG,REPO,PKG,1,2,VERSION,URL,invalid); throw new AssertionError(); }
            catch(java.io.IOException expected) {}
        }
        for (String data:new String[]{"abc","ab","xyz",""}) {
            cases++;
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            try {
                UpdateDownload.copy(new java.io.ByteArrayInputStream(data.getBytes()),out,3,SHA,p->{});
                if(!"abc".equals(data) || !"abc".equals(out.toString())) throw new AssertionError();
            } catch(java.io.IOException e) { if("abc".equals(data)) throw e; }
        }
        checkResume();
        System.out.println("PASS: "+cases+" update version and trusted download cases for "+REPO);
    }
}
