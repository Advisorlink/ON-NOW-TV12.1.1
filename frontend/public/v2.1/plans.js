const plans=[
{name:'Netflix',color:'#ff5259',source:'https://www.netflix.com/au/title/81735230',choices:[['Standard with ads',119.88],['Standard',251.88],['Premium',347.88]],default:1},
{name:'Prime Video',color:'#4cc5ff',source:'https://ia.acs.org.au/article/2026/amazon-hikes-annual-prime-membership-from--79-to--99.html',choices:[['Prime monthly',155.88],['Prime annual',99]],default:0},
{name:'Disney+',color:'#86adff',source:'https://www.disneyplus.com/en-au',choices:[['Standard with ads',119.88],['Standard',215.88],['Premium',299.88],['Standard annual',179.99],['Premium annual',249.99]],default:1},
{name:'Spotify',color:'#55e58e',source:'https://www.spotify.com/au/premium/',choices:[['Premium Individual',191.88]],default:0},
{name:'Kayo Sports',color:'#6feea7',source:'https://kayosports.com.au/en-AU/help/articles/31174089040285-how-much-does-a-kayo-subscription-cost',choices:[['Standard',359.88],['Premium',551.88],['Premium annual pass',479.88]],default:0},
{name:'Stan',color:'#70bbff',source:'https://help.stan.com.au/hc/en-us/articles/115005777028-Stan-subscription-plans',choices:[['Basic with Ads',119.88],['Standard',215.88],['Premium',287.88],['Standard + Sport',455.88],['Premium + Sport',527.88]],default:1}
,
{name:'BINGE',color:'#ba55ff',source:'https://binge.com.au/en-AU/help/articles/31655266163485-how-much-does-a-binge-subscription-cost',choices:[['Basic with ads',120],['Standard',228],['Premium',264],['Basic annual',79],['Standard annual',149],['Premium annual',179]],default:1},
{name:'Paramount+',color:'#5285ff',source:'https://support.paramountplus.com/s/article/PI-How-much-does-Paramount-cost?language=en_US',choices:[['Basic with ads',95.88],['Basic annual',70.99]],default:0},
{name:'Apple TV',color:'#a5c8ff',source:'https://www.apple.com/au/apple-tv/',choices:[['Monthly',191.88]],default:0},
{name:'HBO Max',color:'#8172ff',source:'https://www.hbomax.com/au/en',choices:[['Basic with ads annual',119.88]],default:0},
{name:'Foxtel Now',color:'#ff7839',source:'https://www.foxtel.com.au/now/support/faqs.html',choices:[['Starter',300],['Sport + Movies',1008],['Ultimate',1248]],default:1},
{name:'BritBox',color:'#83dfff',source:'https://www.britbox.com/au/',choices:[['Monthly',167.88],['Annual',139.99]],default:0},
{name:'Apple Music',color:'#ff4f7e',source:'https://www.apple.com/au/apple-music/',choices:[['Individual',179.88],['Family',287.88],['Student',95.88]],default:0},
{name:'UFC Fight Pass',color:'#ff484d',source:'https://apps.apple.com/au/app/ufc/id534568162?platform=tv',choices:[['iOS monthly',179.88]],default:0},
{name:'YouTube Premium',color:'#ff424f',source:'https://www.youtube.com/premium',choices:[],default:0,manual:true},
{name:'Crunchyroll',color:'#ff921c',source:'https://www.crunchyroll.com/premium/',choices:[],default:0,manual:true},
{name:'Amazon Music Unlimited',color:'#40c6ff',source:'https://music.amazon.com.au/',choices:[],default:0,manual:true},
{name:'DAZN',color:'#9bd4f4',source:'https://www.dazn.com/en-AU/welcome',choices:[],default:0,manual:true}
];
window.onNowPlans=plans;
