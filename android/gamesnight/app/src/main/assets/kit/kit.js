/* Shared phone page: joining, the lobby, staying connected and following the room. A game page sets GAME = {title, accent} and draw(S) which returns
   {who, hint, html} for the play screen. */
(function(){const q=new URLSearchParams(location.search);if(!q.get('gn'))return;sessionStorage.gn=q.get('gn');if(q.get('name'))localStorage.kName=q.get('name');try{history.replaceState(null,'','/')}catch(e){}})();
const $=id=>document.getElementById(id),COL=GAME.cols||['#2e9bff','#ff3ea5','#ffc21f','#3cd26e','#c86eff','#ff8c28','#6fe0ff','#ff4a55'],PIPS=[[],[4],[0,8],[0,4,8],[0,2,6,8],[0,2,4,6,8],[0,2,3,5,6,8]];
const esc=s=>String(s).replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));
const buzz=p=>{if(navigator.vibrate)navigator.vibrate(p)};
function dieHtml(n,cls,attr){let h='<div class="die '+(cls||'')+'" '+(attr||'')+'>';for(let i=0;i<9;i++)h+='<i'+(PIPS[n||1].includes(i)?' class="o"':'')+'></i>';return h+'</div>'}
document.documentElement.style.setProperty('--ac',GAME.accent);
const TT=s=>GAME.logo?'<img class="lg'+s+'" src="logo.png" alt="'+GAME.title+'">':'<div class="title'+s+'">'+GAME.title+'</div>';
document.body.innerHTML='<div id="lost">Reconnecting to the TV…</div><div id="app">'+
 '<div class="screen on" id="sJoin"><img class="gn" src="gn.png" alt="" onerror="this.style.display=\'none\'">'+TT('')+'<div class="sub">Type your name to play</div><input id="name" class="glass" maxlength="12" placeholder="Your name" autocomplete="off" data-testid="name-input"><div style="flex:1"></div><button class="go" id="join" data-testid="join-button">Join Game</button></div>'+
 '<div class="screen" id="sLobby"><img class="gn" src="gn.png" alt="" onerror="this.style.display=\'none\'">'+TT('')+'<div class="sub" id="lobbySub" data-testid="lobby-status"></div><div class="list" id="lobbyList"></div><div id="hostBox"><div id="botBox"><h3>Computer players</h3><div class="seg" id="bots"></div></div><div id="optBox"><h3 id="optName"></h3><div class="seg" id="opts"></div></div></div><div style="flex:1"></div><button class="go" id="start" data-testid="start-button">&#9654; Play</button><button class="ghost" id="edit" style="margin-top:10px" data-testid="change-name-button">Change name</button></div>'+
 '<div class="screen" id="sPlay"><img class="gn sm" src="gn.png" alt="" onerror="this.style.display=\'none\'">'+TT(' sm')+(GAME.sec?'<div class="sec">'+GAME.sec+'</div>':'')+'<div class="conn"><b data-testid="connected-pill">Connected to TV</b><span id="meName"></span></div><div id="who" data-testid="turn-status"></div><div id="hint" data-testid="turn-hint"></div><div id="game" data-testid="game-area"></div></div></div>'+
 '<div class="modal" id="mOver"><img class="gn" src="gn.png" alt="" onerror="this.style.display=\'none\'">'+TT('')+'<h1 id="overT" data-testid="result-title"></h1><div class="sub" id="overS" data-testid="result-detail"></div><button class="go" id="again" data-testid="play-again-button">&#9654; Play again</button></div>';
let ws,S=null,joined=false,editing=false,cache={},wasOver=false;
let id=localStorage.kId;if(!id){id=Math.random().toString(36).slice(2)+Date.now().toString(36);localStorage.kId=id}
$('name').value=localStorage.kName||'';
function put(k,html){if(cache[k]!==html){cache[k]=html;$(k).innerHTML=html;return true}return false}
function send(o){if(ws&&ws.readyState==1)ws.send(JSON.stringify(o))}
function join(){send({t:'join',id,name:$('name').value.trim()||'Player'});joined=true;editing=false}
let sock=0,retry=0,lastRx=0,gnT=0;
function lost(on){$('lost').style.display=on?'block':'none';if(!sessionStorage.gn)return;
 if(!on){clearTimeout(gnT);gnT=0}else if(!gnT)gnT=setTimeout(()=>{gnT=0;const u='http://'+location.hostname+':'+sessionStorage.gn+'/';
  fetch(u+'ping',{mode:'no-cors',cache:'no-store'}).then(()=>location.replace(u)).catch(()=>{})},2500)}
function connect(){clearTimeout(retry);const n=++sock,old=ws;
 if(old){old.onopen=old.onmessage=old.onclose=old.onerror=null;try{old.close()}catch(e){}}
 const s=ws=new WebSocket('ws://'+location.host+'/ws');lastRx=Date.now();
 s.onopen=()=>{if(n!=sock)return;lastRx=Date.now();lost(false);if(joined||localStorage.kName)join()};
 s.onmessage=e=>{if(n!=sock)return;lastRx=Date.now();lost(false);const m=JSON.parse(e.data);if(m.t=='state'){S=m;render()}else if(window.onExtra)onExtra(m)};
 s.onclose=s.onerror=()=>{if(n!=sock)return;lost(true);clearTimeout(retry);retry=setTimeout(connect,1200)}}
function check(wake){if(document.hidden)return;const st=ws?ws.readyState:3,quiet=Date.now()-lastRx;
 if(st>1||quiet>(st==0?5000:wake?4500:9000)){lost(true);connect()}else send({t:'ping'})}
setInterval(()=>check(false),3000);
document.addEventListener('visibilitychange',()=>check(true));
['pageshow','focus','online'].forEach(ev=>window.addEventListener(ev,()=>check(true)));
$('join').onclick=()=>{localStorage.kName=$('name').value.trim()||'Player';join();buzz(20);render()};
$('edit').onclick=()=>{editing=true;render()};
$('start').onclick=$('again').onclick=()=>send({t:'start'});
function show(s){['sJoin','sLobby','sPlay'].forEach(x=>$(x).classList.toggle('on',x==s))}
function vis(k,on){$(k).style.display=on?'block':'none'}
function render(){
 if(!joined||editing){show('sJoin');return}
 if(!S)return;
 $('mOver').classList.toggle('on',S.phase==3);
 if(S.phase==3){$('overT').textContent=S.won?'You win!':S.winner?S.winner+' wins!':'Game over';$('overS').textContent=S.msg||'';vis('again',S.host);if(S.won&&!wasOver)buzz([80,60,80,60,200]);wasOver=true;return}
 wasOver=false;
 if(S.phase==0||S.me<0){show('sLobby');const wait=S.phase!=0,n=S.players.length;
  $('lobbySub').textContent=wait?'A game is being played. You are in for the next one':S.host?(n+S.bots<S.min?(S.maxBots>0?'Add a computer player, or wait for another phone':'Waiting for more players to join'):'Start when everyone is in'):'Waiting for '+(S.players[0]?S.players[0].name:'the host')+' to start';
  put('lobbyList',S.players.map((p,i)=>'<div class="li glass" style="--c:'+COL[i%8]+'"><i style="background-image:'+(sessionStorage.gn&&!p.bot?'url(http://'+location.hostname+':'+sessionStorage.gn+'/face?n='+encodeURIComponent(p.name)+'),':'')+'url(av'+(p.av%25)+'.jpg)"></i><span>'+esc(p.name)+'</span><small>'+(wait?esc(p.score):p.wins?'★ '+p.wins:'')+'</small></div>').join(''));
  vis('hostBox',S.host&&!wait);vis('start',S.host&&!wait);vis('edit',!wait);$('start').disabled=n+S.bots<S.min;vis('botBox',S.maxBots>0);vis('optBox',S.opts.length>0);$('optName').textContent=S.optName;
  put('bots',Array.from({length:S.maxBots+1},(x,i)=>'<button class="'+(i==S.bots?'sel':'')+'" data-testid="bots-'+i+'" onclick="send({t:\'bots\',v:'+i+'})">'+i+'</button>').join(''));
  put('opts',S.opts.map((o,i)=>'<button class="'+(i==S.opt?'sel':'')+'" data-testid="opt-'+i+'" onclick="send({t:\'opt\',v:'+i+'})">'+esc(o)+'</button>').join(''));return}
 show('sPlay');$('meName').textContent=S.name;const v=draw(S);$('who').className=v.mine?'me':'';$('who').textContent=v.who;$('hint').textContent=S.msg||v.hint||'';
 if(v.mine&&!render.mine)buzz([60,50,60]);render.mine=v.mine;
 const old=$('g'),keep=old?old.value:'',foc=old&&document.activeElement===old;
 if(put('game',v.html)){const g=$('g');if(g&&keep){g.value=keep}if(g&&foc)g.focus();if(window.after)after(S)}}
connect();{const sc=document.createElement('script');sc.src='rules.js';document.head.appendChild(sc)}
