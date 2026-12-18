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
    public static void main(String[] args) throws Exception {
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
        System.out.println("PASS: "+cases+" update version and trusted download cases for "+REPO);
    }
}
