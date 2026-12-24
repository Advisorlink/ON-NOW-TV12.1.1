/* No download code any more: anyone can download. */
(function(){
if(/[?&]embed/.test(location.search))return;
/* The downloads only work in Chrome on Android. From any other browser the page reopens in Chrome and carries on with the same download. */
var ua=navigator.userAgent,qs=new URLSearchParams(location.search),all=function(){return Array.prototype.slice.call(document.querySelectorAll('a.dl,a.gated'));};
var other=/Android/i.test(ua)&&!qs.has('here')&&(!/Chrome\/\d/.test(ua)||/SamsungBrowser|EdgA|OPR\/|Opera|Firefox|UCBrowser|DuckDuckGo|; wv\)|FBAN|FBAV|Instagram|MiuiBrowser|HuaweiBrowser|YaBrowser|Vivaldi/i.test(ua));
function toChrome(b){var n=all().indexOf(b),p=location.host+location.pathname;
  location.href='intent://'+p+'?go='+n+'#Intent;scheme=https;package=com.android.chrome;S.browser_fallback_url='+encodeURIComponent('https://'+p+'?here=1&go='+n)+';end';}
if(qs.has('go'))addEventListener('load',function(){setTimeout(function(){var b=all()[+qs.get('go')];if(b){b.scrollIntoView({block:'center'});b.click();}},700);});
document.addEventListener('click',function(e){var b=e.target.closest&&e.target.closest('a.dl,a.gated');if(!b)return;
  if(other&&!b.classList.contains('ios')){e.preventDefault();e.stopImmediatePropagation();toChrome(b);return;}
},true);
})();
