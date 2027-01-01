package app.onlyfy;

import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Offline Spotify-shaped test page. Never shipped in the release APK. */
final class CarFixtureServer implements AutoCloseable {
    private final ServerSocket server;
    /** Puts a script in the page that the ad blocker knows as an ad. */
    volatile boolean withAd;
    /** Added at the end of the page. */
    volatile String extra="";
    final java.util.concurrent.atomic.AtomicInteger pages=new java.util.concurrent.atomic.AtomicInteger(), ads=new java.util.concurrent.atomic.AtomicInteger();
    /** Pages that fail before the server works: "text" as from Spotify's servers, "dialog" as from Spotify itself. */
    final java.util.Queue<String> failures=new java.util.concurrent.ConcurrentLinkedQueue<>();
    /** Tells the server whenever the browser puts the page to sleep or wakes it. */
    static final String TELLS_SLEEP="<script>document.addEventListener('visibilitychange',()=>fetch('/visibility/'+document.visibilityState))</script>";
    volatile boolean hidden;
    /** Tells the server how large the browser draws the page, in hundredths, and how wide the page is. */
    static final String TELLS_SCALE="<script>{let told='';setInterval(()=>{const now=Math.round(devicePixelRatio*100)+'/'+innerWidth;if(now!==told){told=now;fetch('/scale/'+now);}},200);}</script>";
    volatile int scale, width;
    /** Reports a song to Spotify's playback service, and tells the server where the list in the answer leads after it. */
    static final String TELLS_NEXT="<script>(async()=>{const answer=await fetch('/track-playback/v1/devices/test/state',{method:'PUT',body:JSON.stringify({state_ref:{state_machine_id:'m',state_id:'one',paused:false}})});"+
        "const list=(await answer.json()).state_machine;fetch('/after/'+list.states[0].transitions.advance.state_index);})()</script>";
    /** A song, an ad and another song. */
    private static final String LIST="{\"state_machine\":{\"state_machine_id\":\"m\",\"tracks\":[{\"content_type\":\"TRACK\",\"metadata\":{\"uri\":\"spotify:track:one\"}},"+
        "{\"content_type\":\"AD\",\"metadata\":{\"uri\":\"spotify:ad:two\"}},{\"content_type\":\"TRACK\",\"metadata\":{\"uri\":\"spotify:track:three\"}}],"+
        "\"states\":[{\"state_id\":\"one\",\"track\":0,\"transitions\":{\"advance\":{\"state_index\":1,\"paused\":false}}},{\"state_id\":\"two\",\"track\":1,\"transitions\":{\"advance\":{\"state_index\":2,\"paused\":false}}},"+
        "{\"state_id\":\"three\",\"track\":2,\"transitions\":{}}]},\"updated_state_ref\":{\"state_index\":0,\"paused\":false}}";
    volatile int afterSong=-1;
    /** As without internet: every connection ends before an answer. */
    volatile boolean down;
    CarFixtureServer() throws IOException { this(false); }
    /** Like Spotify after a cold start: the page comes first, then its Play button works, and only later its player. */
    CarFixtureServer(boolean slow) throws IOException {
        String html=slow?HTML.replace("render();document.addEventListener","setTimeout(render,1500);document.addEventListener")
            .replace("audio.play();}","if(performance.now()>9000)audio.play();}")
            .replace("<audio loop>","<button data-testid=\"control-button-playpause\" aria-label=\"Play\" disabled onclick=\"audio.paused?play('Car song'):audio.pause()\">Play</button><audio loop>")
            .replace("let quiet=false;","const bar=document.querySelector('[data-testid=control-button-playpause]');setTimeout(()=>bar.disabled=false,4000);"+
                "audio.addEventListener('playing',()=>bar.setAttribute('aria-label','Pause'));audio.addEventListener('pause',()=>bar.setAttribute('aria-label','Play'));let quiet=false;"):HTML;
        server=new ServerSocket(0,8,InetAddress.getByName("127.0.0.1"));
        Thread worker=new Thread(()->{
            int searchLoads=0;
            while(!server.isClosed()) {
                try(Socket socket=server.accept()) {
                    if(down) continue;
                    socket.setSoTimeout(3000);
                    BufferedReader in=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.UTF_8));
                    String request=in.readLine();
                    if(request==null) continue;
                    android.util.Log.i("OnlyFyCarTest","Fixture received HTTP request");
                    String line;
                    int body=0;
                    while((line=in.readLine())!=null&&!line.isEmpty())
                        if(line.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:")) body=Integer.parseInt(line.substring(15).trim());
                    while(body-->0&&in.read()>=0) {}
                    boolean list=request.startsWith("PUT /track-playback/");
                    boolean retrySearch=request.startsWith("GET /search/Retry%20album ");
                    if(request.startsWith("GET /ads/slideup.js ")) ads.incrementAndGet();
                    else if(request.startsWith("GET /visibility/")) hidden=request.startsWith("GET /visibility/hidden");
                    else if(request.startsWith("GET /scale/")) {
                        String[] told=request.split(" ")[1].split("/");
                        width=Integer.parseInt(told[3]); scale=Integer.parseInt(told[2]);
                    }
                    else if(request.startsWith("GET /after/")) afterSong=Character.digit(request.charAt(11),10);
                    else if(!list&&!request.startsWith("GET /favicon")) pages.incrementAndGet();
                    boolean searchReady=retrySearch&&++searchLoads>1;
                    byte[] content=(withAd?html.replaceFirst("<body>","<body><script src=\"/ads/slideup.js\"></script>"):html).replace("</body>",extra+"</body>").replace("SEARCH_READY",Boolean.toString(searchReady)).getBytes(StandardCharsets.UTF_8);
                    OutputStream out=socket.getOutputStream();
                    if(list) content=LIST.getBytes(StandardCharsets.UTF_8);
                    String failure=list||request.startsWith("GET /favicon")?null:failures.poll();
                    if("text".equals(failure)) content="upstream request timeout".getBytes(StandardCharsets.UTF_8);
                    if("dialog".equals(failure)) content=("<!doctype html><script>window.spotify=1</script><div id=\"main\"></div><div role=\"dialog\" aria-modal=\"true\"><h1>Something went wrong</h1>"+
                        "<p>Try reloading the page.</p><button onclick=\"location.reload()\">Reload page</button></div>").getBytes(StandardCharsets.UTF_8);
                    out.write(("HTTP/1.1 "+("text".equals(failure)?"504 Gateway Timeout\r\nContent-Type: text/plain":"200 OK\r\nContent-Type: text/html; charset=utf-8")+"\r\nCache-Control: no-store\r\nContent-Length: "+content.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                    out.write(content); out.flush();
                } catch(IOException ignored) {}
            }
        },"OnlyFy test fixture");
        worker.setDaemon(true);worker.start();
    }
    String origin(){return "http://127.0.0.1:"+server.getLocalPort();}
    @Override public void close() throws IOException {server.close();}
    private static final String HTML="""
        <!doctype html><html><head><meta name="viewport" content="width=device-width"><title>Car browse fixture</title></head>
        <body><div id="Desktop_LeftSidebar_Id">
        <button aria-pressed="false">Playlists</button><button aria-pressed="false">Artists</button><button aria-pressed="false">Albums</button>
        <a href="/playlist/testplaylist">Car playlist</a><a href="/album/testalbum">Car album</a>
        <a href="/artist/testartist">Car artist</a>
        </div><button data-testid="home-button">Home</button><input data-testid="search-input"><main id="main-view"></main>
        <button data-testid="control-button-queue">Queue</button>
        <button data-testid="control-button-shuffle" aria-pressed="false">Shuffle</button>
        <button data-testid="control-button-repeat" aria-label="Enable repeat">Repeat</button>
        <audio loop></audio>
        <script>
        const main=document.querySelector('main'), audio=document.querySelector('audio');
        const samples=16000*12,wav=new ArrayBuffer(44+samples*2),dv=new DataView(wav);
        function ascii(o,s){for(let i=0;i<s.length;i++)dv.setUint8(o+i,s.charCodeAt(i));}
        ascii(0,'RIFF');dv.setUint32(4,36+samples*2,true);ascii(8,'WAVE');ascii(12,'fmt ');
        dv.setUint32(16,16,true);dv.setUint16(20,1,true);dv.setUint16(22,1,true);
        dv.setUint32(24,16000,true);dv.setUint32(28,32000,true);dv.setUint16(32,2,true);dv.setUint16(34,16,true);
        ascii(36,'data');dv.setUint32(40,samples*2,true);
        for(let i=0;i<samples;i++)dv.setInt16(44+i*2,Math.round(1000*Math.sin(i*440*2*Math.PI/16000)),true);
        audio.src=URL.createObjectURL(new Blob([wav],{type:'audio/wav'}));
        function play(title){
          // Like some phones: a press on this page does nothing while music plays.
          if(!audio.paused&&location.pathname==='/playlist/letterfixture')return;
          navigator.mediaSession.metadata=new MediaMetadata({title,artist:'Car artist'});audio.play();}
        audio.addEventListener('playing',()=>{navigator.mediaSession.playbackState='playing';navigator.mediaSession.setPositionState({duration:audio.duration,position:audio.currentTime,playbackRate:1});});
        // After Next the queue does not open until the song is sought.
        let queueBroken=false;
        let quiet=false;
        audio.addEventListener('volumechange',()=>{
          if(quiet===audio.volume<.5)return;
          quiet=audio.volume<.5;
          navigator.mediaSession.metadata=new MediaMetadata({title:quiet?'Quiet song':'Car song',artist:'Car artist'});
        });
        audio.addEventListener('pause',()=>{
          navigator.mediaSession.playbackState='paused';
          for(const control of document.querySelectorAll('[data-testid=control-button-shuffle],[data-testid=control-button-repeat]')){
            control.disabled=true;
            setTimeout(()=>control.disabled=false,950);
          }
        });
        navigator.mediaSession.setActionHandler('play',()=>audio.play());
        navigator.mediaSession.setActionHandler('pause',()=>audio.pause());
        navigator.mediaSession.setActionHandler('nexttrack',()=>{queueBroken=true;document.querySelector('#queue-panel')?.remove();navigator.mediaSession.metadata=new MediaMetadata({title:'Car next',artist:'Car artist'});});
        navigator.mediaSession.setActionHandler('previoustrack',()=>{queueBroken=false;navigator.mediaSession.metadata=new MediaMetadata({title:'Car song',artist:'Car artist'});});
        navigator.mediaSession.setActionHandler('seekto',e=>{queueBroken=false;audio.currentTime=e.seekTime;navigator.mediaSession.setPositionState({duration:audio.duration,position:audio.currentTime,playbackRate:1});});
        function render(){
          if(location.pathname==='/')main.innerHTML='<section><h2>Recommended</h2><a href="/section/recommended">Show all</a><a href="/playlist/testplaylist"><img loading="lazy" style="display:none" src="https://pickasso.spotifycdn.com/image/ab67c0de0000bada/dt/v1/img/dw/cover">Car playlist</a></section>';
          else if(location.pathname==='/artist/testartist')main.innerHTML='<h2>Popular</h2><div data-testid="tracklist-row"><a href="/track/artisttrack">Artist song</a><a href="/artist/testartist">Car artist</a><a href="/album/testalbum">Car album</a><button data-testid="play-track-button">Play</button></div><section><a href="/album/otheralbum">Other album</a></section>';
          else if(location.pathname==='/search')main.innerHTML='<section><h2>Browse all</h2><a href="/genre/testgenre">Car genre</a></section>';
          else if(decodeURIComponent(location.pathname)==='/search/Retry album')main.innerHTML=SEARCH_READY?'<a href="/album/testalbum">Retry album</a>':'<p>Loading…</p>';
          else if(decodeURIComponent(location.pathname)==='/search/While playing')main.innerHTML='<a href="/album/testalbum">While playing</a>';
          else if(location.pathname==='/playlist/hugefixture')main.innerHTML='<div role="grid" aria-rowcount="2600" data-testid="playlist-tracklist">'+Array.from({length:2600},(_,index)=>
            '<div role="row" aria-rowindex="'+(index+1)+'" data-testid="tracklist-row"><img src="https://i.scdn.co/image/ab67616d00001e02'+String(index).padStart(24,'0')+'"><a href="/track/'+String(index).padStart(22,'h')+'">Huge song with a longer name '+(index+1)+'</a><a href="/artist/testartist">Car artist and another artist</a></div>').join('')+'</div>';
          else if(location.pathname==='/playlist/batchfixture')main.innerHTML='<div role="grid" aria-rowcount="420" data-testid="playlist-tracklist">'+Array.from({length:420},(_,index)=>
            '<div role="row" aria-rowindex="'+(index+1)+'" data-testid="tracklist-row"><a href="/track/batch'+index+'">Batch song '+(index+1)+'</a></div>').join('')+'</div>';
          else if(location.pathname==='/playlist/letterfixture')main.innerHTML='<div data-testid="action-bar"><button data-testid="play-button" aria-label="Play all">Play all</button></div><div role="grid" aria-rowcount="130" data-testid="playlist-tracklist">'+Array.from({length:130},(_,index)=>
            '<div role="row" aria-rowindex="'+(index+1)+'" data-testid="tracklist-row"><a href="/track/letter'+index+'">'+String.fromCharCode(65+index*7%26)+' song '+(index+1)+'</a><button data-testid="play-track-button">Play</button></div>').join('')+'</div>';
          else main.innerHTML=(location.pathname==='/playlist/linklessfixture'?'<h1>Linkless list</h1>':'')+'<div data-testid="action-bar"><button data-testid="play-button" aria-label="Play all">Play all</button><button data-testid="context-shuffle-button" aria-pressed="false">Shuffle</button></div><div data-testid="tracklist-row"><a href="/track/testtrack">Car song</a><button data-testid="play-track-button" aria-label="Play Car song">Play</button></div><div data-testid="tracklist-row"><a href="/track/shuffletrack">Shuffle song</a><button data-testid="play-track-button" aria-label="Play Shuffle song">Play</button></div>';
          const contextShuffle=main.querySelector('[data-testid=context-shuffle-button]');
          if(contextShuffle)contextShuffle.onclick=()=>contextShuffle.dataset.pressed='true';
          main.querySelectorAll('button:not([data-testid=context-shuffle-button])').forEach(b=>b.onclick=()=>{
            const row=b.closest('[data-testid=tracklist-row]');
            // The switch above the list is for Premium only: pressing it spoils the test.
            const title=contextShuffle?.dataset.pressed?'Premium only':row?.querySelector('a')?.textContent||(shuffleMode===1?'Shuffle song':'Car song');
            play(title);
          });
        }
        document.querySelector('[data-testid=control-button-queue]').onclick=()=>{
          if(queueBroken||document.querySelector('#queue-panel'))return;
          const panel=document.createElement('div');panel.id='queue-panel';document.body.appendChild(panel);
          setTimeout(()=>{
            const row='<div data-testid="queue-track"><a href="/track/queuedtrack">Queued song</a></div>';
            panel.innerHTML=row+row;
          },350);
        };
        const shuffle=document.querySelector('[data-testid=control-button-shuffle]'),repeat=document.querySelector('[data-testid=control-button-repeat]');
        let shuffleMode=0;
        shuffle.onclick=()=>{
          if(!navigator.mediaSession.metadata)return;
          shuffleMode=(shuffleMode+1)%3;
          shuffle.setAttribute('aria-pressed',['false','true','mixed'][shuffleMode]);
        };
        let repeatMode=0;
        repeat.onclick=()=>{repeatMode=(repeatMode+1)%3;repeat.setAttribute('aria-label',['Enable repeat','Enable repeat one','Disable repeat'][repeatMode]);};
        addEventListener('popstate',render);
        render();document.addEventListener('click',e=>{const a=e.target.closest('a');if(a){e.preventDefault();history.pushState({},'',a.getAttribute('href'));render();}});
        document.querySelector('[data-testid="home-button"]').onclick=()=>{history.pushState({},'','/');render();};
        document.querySelector('[data-testid="search-input"]').oninput=event=>{
          history.pushState({},'','/search/'+encodeURIComponent(event.target.value));render();
        };
        document.querySelectorAll('#Desktop_LeftSidebar_Id button').forEach(b=>b.onclick=()=>b.setAttribute('aria-pressed',b.getAttribute('aria-pressed')==='true'?'false':'true'));
        setTimeout(()=>document.querySelector('#Desktop_LeftSidebar_Id').insertAdjacentHTML('beforeend',
          '<div><img src="https://i.scdn.co/image/fixture-art"><span>Other artist</span><small>Artist</small></div>'+
          // Spotify's library rows have no link; only a click opens them.
          '<div onclick="history.pushState({},\\'\\',\\'/playlist/linklessfixture\\');render()"><img src="https://i.scdn.co/image/fixture-art2"><span>Linkless list</span><small>Playlist</small></div>'+
          '<a href="/playlist/testplaylist2">Car playlist 2</a>'),500);
        </script></body></html>
        """;
}

