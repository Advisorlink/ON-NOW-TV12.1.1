/* Asks for the download code before any Download button works. The code itself is not written here, only a fingerprint of it. */
(function(){
if(/[?&]embed/.test(location.search))return;
var KEY='onnow-dl-ok',WANT=1996419647,ok=false,pending=null;
try{ok=sessionStorage.getItem(KEY)==='1';}catch(e){}
function fp(t){var h=0x811c9dc5,s='onnow:'+t+':v2.1';for(var i=0;i<s.length;i++){h^=s.charCodeAt(i);h=Math.imul(h,0x01000193)>>>0;}return h;}
var css=document.createElement('style');css.textContent=
'.gate{position:fixed;inset:0;z-index:999;display:none;align-items:center;justify-content:center;padding:22px;background:rgba(4,6,14,.72);backdrop-filter:blur(14px);-webkit-backdrop-filter:blur(14px)}'+
'.gate.on{display:flex;animation:gfade .25s ease}'+
'.gate form{width:100%;max-width:400px;padding:30px 26px 24px;border-radius:26px;text-align:center;color:#fff;font-family:Geist,system-ui,sans-serif;background:linear-gradient(180deg,#0D2A4A,#0b0d1f);box-shadow:0 0 0 1px rgba(159,227,250,.28),0 40px 90px -20px #000,0 0 90px -30px rgba(33,144,227,.9);animation:grise .35s cubic-bezier(.2,.8,.2,1)}'+
'.gate .lk{width:54px;height:54px;margin:0 auto 16px;border-radius:17px;display:flex;align-items:center;justify-content:center;color:#9FE3FA;background:rgba(159,227,250,.1);box-shadow:0 0 0 1px rgba(159,227,250,.4) inset}'+
'.gate .lk svg{width:24px;height:24px}'+
'.gate h3{font-size:23px;font-weight:800;letter-spacing:-.03em;margin:0 0 8px}'+
'.gate p{font-size:14.5px;line-height:1.5;color:#b9c0d8;margin:0}'+
'.gate input{width:100%;margin:20px 0 0;padding:15px 10px;border-radius:16px;border:0;outline:0;text-align:center;font:700 28px/1 "Geist Mono",ui-monospace,monospace;letter-spacing:.42em;text-indent:.42em;color:#fff;background:rgba(255,255,255,.06);box-shadow:0 0 0 1px rgba(255,255,255,.16) inset;transition:box-shadow .2s}'+
'.gate input:focus{box-shadow:0 0 0 2px #9FE3FA inset}'+
'.gate .er{min-height:20px;margin-top:10px;font-size:13.5px;color:#FFB4C0}'+
'.gate .go{width:100%;margin-top:8px;padding:15px;border:0;border-radius:99px;cursor:pointer;font:700 16px Geist,system-ui,sans-serif;color:#fff;background:linear-gradient(180deg,#48BBFA,#2190E3);box-shadow:0 14px 34px -12px rgba(33,144,227,.9);transition:transform .15s}'+
'.gate .go:active{transform:scale(.97)}'+
'.gate .no{margin-top:10px;padding:10px;border:0;background:none;cursor:pointer;font:500 14px Geist,system-ui,sans-serif;color:#8d96b3}'+
'.gate .shake{animation:gshake .35s}'+
'@keyframes gfade{from{opacity:0}}@keyframes grise{from{opacity:0;transform:translateY(24px) scale(.96)}}@keyframes gshake{25%{transform:translateX(-8px)}75%{transform:translateX(8px)}}';
document.head.appendChild(css);
var g=document.createElement('div');g.className='gate';g.setAttribute('data-testid','download-code-popup');
g.innerHTML='<form novalidate><div class="lk"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><rect x="4" y="11" width="16" height="10" rx="2.5"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/></svg></div>'+
'<h3 data-testid="download-code-title">Enter your download code</h3>'+
'<p data-testid="download-code-message">Contact Jason for the code and installation instructions.</p>'+
'<input data-testid="download-code-input" type="text" inputmode="numeric" autocomplete="off" maxlength="8" aria-label="Download code" placeholder="&bull;&bull;&bull;&bull;">'+
'<div class="er" data-testid="download-code-error" role="alert"></div>'+
'<button class="go" type="submit" data-testid="download-code-submit">Unlock download</button>'+
'<button class="no" type="button" data-testid="download-code-cancel">Cancel</button></form>';
document.body.appendChild(g);
var f=g.firstChild,inp=g.querySelector('input'),er=g.querySelector('.er');
function shut(){g.classList.remove('on');pending=null;}
g.addEventListener('click',function(e){if(e.target===g)shut();});
g.querySelector('.no').addEventListener('click',shut);
addEventListener('keydown',function(e){if(e.key==='Escape')shut();});
f.addEventListener('submit',function(e){e.preventDefault();
  if(fp(inp.value.trim())===WANT){ok=true;try{sessionStorage.setItem(KEY,'1');}catch(x){}var b=pending;shut();if(b)b.click();}
  else{er.textContent=inp.value.trim()?'That code is not right. Contact Jason for the code.':'Type the code Jason gave you.';f.classList.remove('shake');void f.offsetWidth;f.classList.add('shake');inp.select();}});
/* The downloads only work in Chrome on Android. From any other browser the page reopens in Chrome and carries on with the same download. */
var ua=navigator.userAgent,qs=new URLSearchParams(location.search),all=function(){return Array.prototype.slice.call(document.querySelectorAll('a.dl,a.gated'));};
var other=/Android/i.test(ua)&&!qs.has('here')&&(!/Chrome\/\d/.test(ua)||/SamsungBrowser|EdgA|OPR\/|Opera|Firefox|UCBrowser|DuckDuckGo|; wv\)|FBAN|FBAV|Instagram|MiuiBrowser|HuaweiBrowser|YaBrowser|Vivaldi/i.test(ua));
function toChrome(b){var n=all().indexOf(b),p=location.host+location.pathname;
  location.href='intent://'+p+'?go='+n+'#Intent;scheme=https;package=com.android.chrome;S.browser_fallback_url='+encodeURIComponent('https://'+p+'?here=1&go='+n)+';end';}
if(qs.has('go'))addEventListener('load',function(){setTimeout(function(){var b=all()[+qs.get('go')];if(b){b.scrollIntoView({block:'center'});b.click();}},700);});
document.addEventListener('click',function(e){var b=e.target.closest&&e.target.closest('a.dl,a.gated');if(!b)return;
  if(other&&!b.classList.contains('ios')){e.preventDefault();e.stopImmediatePropagation();toChrome(b);return;}
  if(ok)return;
  e.preventDefault();e.stopImmediatePropagation();pending=b;inp.value='';er.textContent='';g.classList.add('on');setTimeout(function(){inp.focus();},60);},true);
})();
