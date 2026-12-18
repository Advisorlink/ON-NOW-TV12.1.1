/* Shows the download filling the button, then points at Chrome's "Open", which goes straight to the install screen. A web page is not allowed to open the installer itself. */
(function(){
if(/[?&]embed/.test(location.search))return;
var css=document.createElement('style');css.textContent=
'.inst{position:fixed;inset:0;z-index:998;display:none;flex-direction:column;align-items:center;justify-content:flex-start;padding:5vh 20px 0;overflow-y:auto;background:linear-gradient(180deg,rgba(4,6,14,.94) 70%,rgba(4,6,14,.75));font-family:Geist,system-ui,sans-serif;color:#fff;text-align:center}'+
'.inst.on{display:flex;animation:ifade .3s ease}'+
'.inst .card{width:100%;max-width:420px;padding:26px 24px 22px;border-radius:26px;background:linear-gradient(180deg,#0D2A4A,#0b0d1f);box-shadow:0 0 0 1px rgba(159,227,250,.28),0 40px 90px -20px #000;animation:irise .4s cubic-bezier(.2,.8,.2,1)}'+
'.inst .tick{width:54px;height:54px;margin:0 auto 14px;border-radius:50%;display:flex;align-items:center;justify-content:center;color:#06231a;background:linear-gradient(180deg,#7df5c2,#3ddc97)}.inst .tick svg{width:26px;height:26px}'+
'.inst h3{font-size:24px;font-weight:800;letter-spacing:-.03em;margin:0 0 6px}'+
'.inst p{font-size:14.5px;line-height:1.5;color:#b9c0d8;margin:0}'+
'.inst .chrome{display:flex;align-items:center;gap:10px;margin:18px 0 6px;padding:12px 14px;border-radius:14px;text-align:left;font-size:13.5px;color:#e8eaf2;background:#2a2c35}'+
'.inst .chrome span{flex:1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}'+
'.inst .chrome b{padding:7px 14px;border-radius:99px;color:#0b57d0;background:#a8c7fa;animation:ipulse 1.3s ease-in-out infinite}'+
'.inst small{display:block;font-size:12.5px;line-height:1.45;color:#8d96b3;margin-top:12px}'+
'.inst .warn{margin-top:14px;padding:13px 14px;border-radius:14px;text-align:left;font-size:13px;line-height:1.5;color:#dfe4f5;background:rgba(255,196,87,.09);box-shadow:0 0 0 1px rgba(255,196,87,.35) inset}.inst .warn b{display:block;color:#ffd27a;margin-bottom:3px}.inst .warn i{font-style:normal;font-weight:700;color:#fff}'+
'.inst .btns{display:flex;gap:10px;margin-top:18px}'+
'.inst button{flex:1;padding:13px;border:0;border-radius:99px;cursor:pointer;font:700 14.5px Geist,system-ui,sans-serif;color:#fff;background:rgba(255,255,255,.1)}.inst button.ok{background:linear-gradient(180deg,#48BBFA,#2190E3)}'+
'.inst .arrow{margin-top:26px;color:#9FE3FA;font-size:13px;font-weight:600;letter-spacing:.04em;animation:ibob 1.1s ease-in-out infinite}.inst .arrow svg{display:block;width:34px;height:34px;margin:8px auto 0}'+
'@keyframes ifade{from{opacity:0}}@keyframes irise{from{opacity:0;transform:translateY(-20px) scale(.96)}}@keyframes ipulse{50%{transform:scale(1.12);box-shadow:0 0 0 6px rgba(168,199,250,.25)}}@keyframes ibob{50%{transform:translateY(10px)}}';
document.head.appendChild(css);
var s=document.createElement('div');s.className='inst';s.setAttribute('data-testid','install-prompt');
s.innerHTML='<div class="card"><div class="tick"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><path d="m5 12.5 4.5 4.5L19 7.5"/></svg></div>'+
'<h3 data-testid="install-prompt-title">Downloaded. Now tap Open</h3>'+
'<p data-testid="install-prompt-text">Your phone is showing this message. Tap <b style="color:#fff">Open</b> and it goes straight to the install screen.</p>'+
'<div class="chrome" aria-hidden="true"><span id="inst-file">File downloaded</span><b>Open</b></div>'+
'<small>Can\'t see it? Pull down from the top of your phone and tap the download. First time only: if Android asks, tap Settings, turn on "Allow from this source", go back and tap Install.</small>'+
'<div class="warn" data-testid="install-prompt-safe"><b>If your phone asks, or shows a warning</b>Give it permission to install: tap <i>Allow</i>, <i>More details</i> or <i>Install anyway</i>. It only asks because the app is not on the Play Store. Jason sent you this one, so it is fine to go ahead.</div>'+
'<div class="btns"><button type="button" data-testid="install-prompt-again">Download again</button><button type="button" class="ok" data-testid="install-prompt-done">Done</button></div></div>'+
'<div class="arrow" aria-hidden="true">Look for "Open" on your screen<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M12 4v15M6 13l6 6 6-6"/></svg></div>';
document.body.appendChild(s);
var again=null;
function shut(){s.classList.remove('on');}
s.querySelector('.ok').addEventListener('click',shut);
s.addEventListener('click',function(e){if(e.target===s)shut();});
s.querySelector('[data-testid="install-prompt-again"]').addEventListener('click',function(){if(again)again();});
/* Called by a page once the file has been handed to the phone. */
window.onnowInstall=function(file,redo){if(!/Android/i.test(navigator.userAgent)&&!window.onnowInstallAlways)return;again=redo||null;document.getElementById('inst-file').textContent=(file||'File')+' downloaded';s.classList.add('on');};
function save(url,name){var a=document.createElement('a');a.href=url;a.download=name;document.body.appendChild(a);a.click();a.remove();}
/* Buttons that link straight to an app file: fetched here so the button can fill up and the page knows when it has finished. */
document.addEventListener('click',function(e){
  var b=e.target.closest&&e.target.closest('a.dl[href$=".apk"]');if(!b||e.defaultPrevented||!window.fetch||!window.ReadableStream)return;
  e.preventDefault();
  var name=b.getAttribute('download')||'app.apk';
  if(b._url){save(b._url,name);window.onnowInstall(name,function(){save(b._url,name);});return;}
  if(b._busy)return;b._busy=true;
  var lbl=b.querySelector('b')||b.querySelector('span'),node=lbl.firstChild&&lbl.firstChild.nodeType===3?lbl.firstChild:lbl,was=node.textContent,shadow=b.style.boxShadow;
  function paint(p){b.style.boxShadow='inset '+Math.round(b.offsetWidth*p)+'px 0 0 rgba(255,255,255,.28)';node.textContent='Downloading '+Math.round(p*100)+'%';}
  paint(0);
  fetch(b.href).then(function(r){if(!r.ok||!r.body)throw 0;var total=+r.headers.get('content-length')||0,got=0,parts=[],rd=r.body.getReader();
    return (function pump(){return rd.read().then(function(x){if(x.done)return parts;parts.push(x.value);got+=x.value.length;if(total)paint(Math.min(1,got/total));return pump();});})();
  }).then(function(parts){b._url=URL.createObjectURL(new Blob(parts,{type:'application/vnd.android.package-archive'}));b.style.boxShadow=shadow;node.textContent='Downloaded';b._busy=false;b.setAttribute('data-done','1');
    save(b._url,name);window.onnowInstall(name,function(){save(b._url,name);});
  }).catch(function(){b.style.boxShadow=shadow;node.textContent=was;b._busy=false;location.href=b.href;});
});
})();
