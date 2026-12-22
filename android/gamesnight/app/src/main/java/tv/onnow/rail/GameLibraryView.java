package tv.onnow.rail;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.*;
import android.util.LruCache;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.io.*;
import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.*;

/** The full-screen CRT game library of the approved v6 design, bound to the real catalogue. */
final class GameLibraryView extends FrameLayout {
 interface Host {
   InputStream open(String url) throws IOException;
   void play(String id,boolean resume);
   void warm(String id);
 }
 static final class Game{
   final String id,name,genre,year,note,cover,thumb,snap,key;final boolean saved;final int letter;
   Game(String id,String name,String genre,String year,String note,String cover,String thumb,String snap,boolean saved){
     this.id=id;this.name=name;this.genre=genre;this.year=year;this.note=note;this.cover=cover;this.thumb=thumb;this.snap=snap;this.saved=saved;
     key=sortKey(name);letter=key.isEmpty()||key.charAt(0)<'A'||key.charAt(0)>'Z'?-1:key.charAt(0)-'A';
   }
 }
 static final int ROWS=7;
 static final float HX=856,HY=146,HS=.65f;
 static final float[] GLASS={179,274,805,255,814,730,161,727};
 static final float[] BOX={1045,477,1466,496,1466,827,1045,851};
 static final String STAGE="arcade/shelf/crt-stage.webp";
 static final String[] DISPLAY={"Super Nintendo","Sega Mega Drive","Atari 2600","Sega Master System","Nintendo NES","Game Boy Advance","Game Boy","Nintendo 64","Arcade"};
 static final String[] DECK={"16-BIT CONSOLE","16-BIT CONSOLE","CLASSIC CONSOLE","8-BIT CONSOLE","8-BIT CONSOLE","32-BIT HANDHELD","8-BIT HANDHELD","64-BIT CONSOLE","COIN-OP COLLECTION"};
 static final int PAPER=0xfff5f7ff,MUTED=0xffb5c5e3,BLUE=0xff4cbaff,LINE=0xff213554;
 private static final long ART_SETTLE_MS=92L;
 final View artLayer, rowsLayer, lettersLayer;
 int artIndex;
 private long artworkDue;
 private boolean artCommitPending;
 private final Runnable commitArt=new Runnable(){public void run(){
    long remaining=artworkDue-android.os.SystemClock.uptimeMillis();
    if(remaining>0){postDelayed(this,remaining);return;}
    artCommitPending=false;
    if(!active())return;
    artIndex=lib.index();warmSelected();artLayer.invalidate();
    Game g=game(artIndex);if(g!=null)host.warm(g.id);
 }};
 final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
 final RectF rr=new RectF();
 final Path clip=new Path();
 final Matrix m=new Matrix();
 final float[] src=new float[8];
 final Typeface medium=Typeface.create("sans-serif-medium",Typeface.BOLD);
 final Typeface normal=Typeface.create("sans-serif",Typeface.NORMAL);
 final Typeface bold=Typeface.create("sans-serif",Typeface.BOLD);
 final AssetManager assets;
 final Host host;
 final LibraryState lib=new LibraryState();
 final ExecutorService decode=Executors.newFixedThreadPool(3);
 final LruCache<String,Bitmap> cache=new LruCache<String,Bitmap>(12*1024*1024){
   @Override protected int sizeOf(String k,Bitmap b){return b.getByteCount();}
 };
 final java.util.HashSet<String> loading=new java.util.HashSet<>();
 final java.util.HashSet<String> missing=new java.util.HashSet<>();
 /** The pictures the screen still wants: a queued decode that is no longer wanted is skipped. */
 final Set<String> wanted=java.util.Collections.newSetFromMap(new ConcurrentHashMap<String,Boolean>());
 @SuppressWarnings("unchecked")
 final ArrayList<Game>[] lists=new ArrayList[RailState.COUNT];
 final int[][] firstByLetter=new int[RailState.COUNT][26];
 static final String[] ALPHABET=new String[26];
 static {for(int i=0;i<26;i++)ALPHABET[i]=String.valueOf((char)('A'+i));}
 Bitmap stage,device;String deviceName;
 float s=1,ox,oy;
 int currentSystem=0;
 float downX,downY;
 long waveStart;
 float waveFrom, waveTo, strengthFrom, strengthTo;
 float waveProgress(long now){return AlphabetWave.ease((now-waveStart)/(float)AlphabetWave.MS);}
 void retarget(boolean active, boolean entering){
   long now=android.os.SystemClock.uptimeMillis();
   float eased=waveProgress(now);
   waveFrom=entering?lib.cursor():AlphabetWave.lerp(waveFrom,waveTo,eased);
   strengthFrom=AlphabetWave.lerp(strengthFrom,strengthTo,eased);
   waveTo=lib.cursor();strengthTo=active?1f:0f;waveStart=now;
 }
 Runnable exit, error;
 /** A drawing fault must not take the app down: the host falls back to the older menu. */
 void broke(){if(error!=null){Runnable r=error;error=null;post(r);}}
 GameLibraryView(Context c,Host h){
  super(c); assets=c.getAssets(); host=h;
  for(int i=0;i<lists.length;i++){lists[i]=new ArrayList<>();java.util.Arrays.fill(firstByLetter[i],-1);}
  artLayer=new View(c){@Override protected void onDraw(Canvas c){try{drawArt(c);}catch(Throwable t){broke();}}};
  artLayer.setLayerType(View.LAYER_TYPE_HARDWARE,null);
  rowsLayer=new View(c){@Override protected void onDraw(Canvas c){try{drawRows(c);}catch(Throwable t){broke();}}};
  lettersLayer=new View(c){@Override protected void onDraw(Canvas c){try{drawLetters(c);}catch(Throwable t){broke();}}};
  addView(artLayer,new FrameLayout.LayoutParams(-1,-1));
  addView(rowsLayer,new FrameLayout.LayoutParams(-1,-1));
  addView(lettersLayer,new FrameLayout.LayoutParams(-1,-1));
  setVisibility(GONE);
  setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
  clip.moveTo(207,278);clip.cubicTo(283,251,747,246,786,266);
  clip.cubicTo(806,273,811,298,814,359);clip.cubicTo(821,479,823,640,808,702);
  clip.cubicTo(798,740,746,732,692,736);clip.cubicTo(543,743,269,738,211,727);
  clip.cubicTo(169,722,166,696,161,638);clip.cubicTo(154,525,155,353,173,299);
  clip.cubicTo(182,284,194,278,207,278);clip.close();
 }
 static String sortKey(String name){String n=java.text.Normalizer.normalize(name.trim(),java.text.Normalizer.Form.NFD).replaceAll("\\p{M}","").toUpperCase(java.util.Locale.ROOT);if(n.startsWith("THE LEGEND OF ZELDA"))return n.substring(14);return n.startsWith("THE ")?n.substring(4):n;}
 /** A new catalogue: every console keeps the game it was on, found again by its id. */
 void catalogue(ArrayList<Game>[] next){
   for(int id=0;id<lists.length;id++){
     ArrayList<Game> old=lists[id],now=next[id];
     String keep=lib.index(id)<old.size()?old.get(lib.index(id)).id:null;
     java.util.Collections.sort(now,new java.util.Comparator<Game>(){public int compare(Game a,Game b){return a.key.compareTo(b.key);}});
     int at=0;java.util.Arrays.fill(firstByLetter[id],-1);
     for(int row=0;row<now.size();row++){Game g=now.get(row);
       if(g.id.equals(keep))at=row;
       if(g.letter>=0&&firstByLetter[id][g.letter]==-1)firstByLetter[id][g.letter]=row;}
     lists[id]=now;lib.set(id,at);
   }
   if(active()){artIndex=lib.index();warmRows();warmSelected();artLayer.invalidate();refresh();}
 }
 int count(int id){return lists[id].size();}
 /** Puts a console's list on the given game; false when the game is not in the library. */
 boolean focus(int id,String game){
   ArrayList<Game> l=lists[id];
   for(int row=0;row<l.size();row++)if(l.get(row).id.equals(game)){lib.set(id,row);return true;}
   return false;
 }
 void enter(int id){
   currentSystem=id;lib.enter(id);artIndex=lib.index();waveStart=0;waveFrom=waveTo=strengthFrom=strengthTo=0;missing.clear();setVisibility(VISIBLE);
   if(stage==null)request(STAGE,0);
   String dk=deviceKey(id);if(dk!=null&&!dk.equals(deviceName)){device=null;deviceName=null;request(dk,0);}
   warmRows();warmSelected();artLayer.invalidate();refresh();
 }
 void close(){removeCallbacks(commitArt);artCommitPending=false;setVisibility(GONE);}
 void dispose(){removeCallbacks(commitArt);decode.shutdownNow();}
 boolean active(){return lib.active();}
 int total(){return lists[currentSystem].size();}
 int top(){return Math.max(0,Math.min(total()-ROWS,lib.index()-3));}
 int letter(int row){Game g=game(row);return g==null?-1:g.letter;}
 int first(int key){return key<0||key>=26?-1:firstByLetter[currentSystem][key];}
 void right(){if(total()==0)return;int n=letter(lib.index());if(lib.enterAlphabet(n)){retarget(true,true);refresh();}}
 void left(){if(lib.commit(first(lib.cursor()))){retarget(false,false);scheduleArt();refresh();}}
 /** Straight to the previous or next letter that has games. */
 void stepLetter(int by){
   if(lib.alphabet()||total()==0)return;
   int from=letter(lib.index());
   if(by<0&&from>=0&&first(from)<lib.index()){lib.set(currentSystem,first(from));scheduleArt();refresh();return;}
   for(int n=from+by;n>=0&&n<26;n+=by)if(first(n)>=0){lib.set(currentSystem,first(n));scheduleArt();refresh();return;}
   if(by<0&&lib.index()>0){lib.set(currentSystem,0);scheduleArt();refresh();}
 }
 void warmRows(){
   wanted.clear();int t=top();
   for(int row=t-7;row<t+ROWS+14;row++){Game g=game(row);if(g!=null&&!g.thumb.isEmpty()){wanted.add(g.thumb);request(g.thumb,256);}}
   Game g=game(artIndex);if(g!=null){if(!g.cover.isEmpty())wanted.add(g.cover);if(!g.snap.isEmpty())wanted.add(g.snap);}
 }
 void warmSelected(){Game g=game(artIndex);if(g==null)return;
   if(!g.snap.isEmpty()){wanted.add(g.snap);request(g.snap,640);}
   if(!g.cover.isEmpty()){wanted.add(g.cover);request(g.cover,640);}
 }
 void scheduleArt(){
   if(lib.index()==artIndex&&!artCommitPending)return;
   artworkDue=android.os.SystemClock.uptimeMillis()+ART_SETTLE_MS;
   if(!artCommitPending){artCommitPending=true;postDelayed(commitArt,ART_SETTLE_MS);}
 }
 void move(int by,boolean wrap){if(lib.alphabet()){if(lib.moveAlphabet(by)){retarget(true,false);lettersLayer.invalidate();}return;}if(lib.move(by,total(),wrap)){scheduleArt();refresh();}}
 void ok(){if(lib.alphabet()){left();return;}Game g=game(lib.index());if(g!=null)host.play(g.id,g.saved);}
 /** Starts the game from the beginning, leaving its saved place alone until it is saved again. */
 void fresh(){if(lib.alphabet())return;Game g=game(lib.index());if(g!=null)host.play(g.id,false);}
 boolean back(){if(lib.alphabet()){left();return false;}boolean leave=lib.back();if(leave)close();else refresh();return leave;}
 void refresh(){Game g=game(lib.index());warmRows();setContentDescription(DISPLAY[currentSystem]+" games. "+(lib.alphabet()?"Alphabet "+(char)(65+lib.cursor())+(first(lib.cursor())<0?" has no games.":" selected."):g==null?"No games.":"Selected: "+g.name+"."));rowsLayer.invalidate();lettersLayer.invalidate();}
 void request(final String key,final int max){
   if(key.isEmpty()||cache.get(key)!=null||missing.contains(key)||decode.isShutdown()||!loading.add(key))return;
   decode.execute(new Runnable(){public void run(){
    Bitmap out=null;final boolean skip=max>0&&!wanted.contains(key);
    if(!skip)try{
      byte[] raw;
      try(InputStream is=max==0?assets.open(key):host.open(key);ByteArrayOutputStream o=new ByteArrayOutputStream()){
        byte[] buf=new byte[8192];int n;while((n=is.read(buf))!=-1)o.write(buf,0,n);raw=o.toByteArray();
      }
      BitmapFactory.Options opts=new BitmapFactory.Options();
      if(max>0){opts.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(raw,0,raw.length,opts);
        int side=Math.max(opts.outWidth,opts.outHeight),sample=1;while(side/(sample*2)>=max)sample*=2;
        opts=new BitmapFactory.Options();opts.inSampleSize=sample;}
      opts.inPreferredConfig=max==0?Bitmap.Config.ARGB_8888:Bitmap.Config.RGB_565;
      out=BitmapFactory.decodeByteArray(raw,0,raw.length,opts);
    }catch(Throwable ignored){}
    final Bitmap b=out;
    post(new Runnable(){public void run(){
      loading.remove(key);
      if(skip)return;
      if(b==null){missing.add(key);return;}
      if(STAGE.equals(key))stage=b;else if(key.startsWith("arcade/shelf/device-")){device=b;deviceName=key;}else cache.put(key,b);
      if(active()){rowsLayer.invalidate();artLayer.invalidate();}
    }});
   }});
 }
 final Game game(int i){ArrayList<Game> l=lists[currentSystem];return i<0||i>=l.size()?null:l.get(i);}
 boolean pushLogical(Canvas canvas){
   s=Math.min(getWidth()/1920f,getHeight()/1080f);if(s<=0)return false;
   ox=(getWidth()-1920*s)/2;oy=(getHeight()-1080*s)/2;
   canvas.save();canvas.translate(ox,oy);canvas.scale(s,s);canvas.clipRect(0,0,1920,1080);
   return true;
 }
 void drawArt(Canvas canvas){
   p.setShader(null);canvas.drawColor(0xff050916);if(!pushLogical(canvas))return;
   p.setShader(new LinearGradient(0,40,1920,1030,new int[]{0xff0a0d1b,0xff060c20,0xff071a43},new float[]{0f,.58f,1f},Shader.TileMode.CLAMP));
   paintRect(canvas,0,0,1920,1080);p.setShader(null);
   paintHero(canvas);paintStage(canvas);paintInfo(canvas);
   canvas.restore();
 }
 void drawRows(Canvas canvas){
   if(!pushLogical(canvas))return;
   label(canvas,"ON NOW",94,65,30,0xffbedfff,bold,Paint.Align.LEFT);
   label(canvas,"RETRO ARCADE",94,94,21,PAPER,bold,Paint.Align.LEFT);
   p.setColor(BLUE);Path logo=new Path();logo.moveTo(67,42);logo.lineTo(85,42);logo.lineTo(63,86);logo.lineTo(45,86);logo.close();canvas.drawPath(logo,p);
   label(canvas,DISPLAY[currentSystem],62,173,DISPLAY[currentSystem].length()>18?60:65,PAPER,bold,Paint.Align.LEFT);
   int n=total();
   label(canvas,DECK[currentSystem]+"   /   "+n+(n==1?" GAME":" GAMES")+(n>ROWS?"   /   "+(lib.index()+1)+" OF "+n:""),66,211,20,0xff75b6ff,medium,Paint.Align.LEFT);
   line(canvas,66,230,714,230,LINE,1.3f);
   if(n==0)label(canvas,"No games here yet",66,300,34,MUTED,medium,Paint.Align.LEFT);
   int t=top();
   for(int i=0;i<ROWS&&t+i<n;i++)row(canvas,i,t+i);
   canvas.restore();
 }
 void drawLetters(Canvas canvas){if(total()==0||!pushLogical(canvas))return;paintAlphabet(canvas);canvas.restore();}
 Bitmap backdrop(Game g){if(g==null)return null;Bitmap b=g.snap.isEmpty()?null:cache.get(g.snap);return b!=null?b:g.cover.isEmpty()?null:cache.get(g.cover);}
 void paintHero(Canvas c){
   Bitmap art=backdrop(game(artIndex));
   if(art==null)return;
   c.save();c.clipRect(690,0,1920,1006);
   float w=1280,h=650,k=Math.max(w/art.getWidth(),h/art.getHeight());
   float aw=art.getWidth()*k,ah=art.getHeight()*k;
   rr.set(1280-aw*.5f,284-ah*.5f,1280+aw*.5f,284+ah*.5f);
   if(deviceKey(currentSystem)!=null){
     float right=Math.min(1920,rr.right),edge=Math.min(1006,rr.bottom);
     int save=c.saveLayer(690,0,right,edge,null);
     p.setColor(0xffffffff);p.setAlpha(176);c.drawBitmap(art,null,rr,p);p.setAlpha(255);
     p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
     p.setShader(new LinearGradient(690,0,1276,0,0x00ffffff,0xffffffff,Shader.TileMode.CLAMP));
     c.drawRect(690,0,right,edge,p);
     p.setShader(new LinearGradient(0,edge-273,0,edge,0xffffffff,0x00ffffff,Shader.TileMode.CLAMP));
     c.drawRect(690,0,right,edge,p);
     p.setShader(null);p.setXfermode(null);c.restoreToCount(save);
   }else{
     p.setColor(0xffffffff);p.setAlpha(187);c.drawBitmap(art,null,rr,p);p.setAlpha(255);
     fade(c,690,0,1920,1006,690,0,1276,0,0xff080e21,0x16080e21);
     fade(c,690,0,1920,1006,0,0,0,830,0x3809132b,0xff071432);
   }
   c.restore();
 }
 /** Game Boy, Game Boy Advance and Arcade show the machine itself in place of the CRT. */
 static String deviceKey(int id){return id==5?"arcade/shelf/device-gba.webp":id==6?"arcade/shelf/device-gb.webp":id==8?"arcade/shelf/device-arcade.webp":null;}
 void paintDeviceStage(Canvas c){
   if(device==null||!deviceKey(currentSystem).equals(deviceName))return;
   final int id=currentSystem;
   float originX,originY,scale,coverX,coverY;float[] q;float ratio;
   if(id==6){originX=1045;originY=151;scale=.81f;coverX=1594;coverY=534;q=new float[]{255,132,503,144,471,342,210,328};ratio=160f/144f;}
   else if(id==5){originX=880;originY=257;scale=.84f;coverX=1712;coverY=518;q=new float[]{355,127,698,138,681,375,325,358};ratio=240f/160f;}
   else{originX=1010;originY=143;scale=.82f;coverX=1634;coverY=538;q=new float[]{294,218,514,197,486,354,254,354};ratio=4f/3f;}
   c.save();c.translate(originX,originY);c.scale(scale,scale);
   rr.set(0,0,device.getWidth(),device.getHeight());p.setAlpha(255);c.drawBitmap(device,null,rr,p);
   Game g=game(artIndex);
   Bitmap snap=g==null||g.snap.isEmpty()?null:cache.get(g.snap);
   if(snap!=null){
     Path glass=new Path();glass.moveTo(q[0],q[1]);for(int j=2;j<8;j+=2)glass.lineTo(q[j],q[j+1]);glass.close();
     c.save();c.clipPath(glass);project(c,snap,q,true,ratio);
     if(id==6){p.setColor(0x305e8425);c.drawPath(glass,p);}
     c.restore();
   }
   c.restore();
   if(g==null)return;
   Bitmap cover=g.cover.isEmpty()?null:cache.get(g.cover);
   if(cover==null&&!g.thumb.isEmpty()&&!missing.contains(g.cover))cover=cache.get(g.thumb);
   float[] face={coverX,coverY+6,coverX+181,coverY+17,coverX+181,coverY+194,coverX,coverY+204};
   if(cover!=null){paintCase(c,coverX,coverY,face);project(c,cover,face,false,1.0f);}
   else if(g.cover.isEmpty()||missing.contains(g.cover)){
     paintCase(c,coverX,coverY,face);
     label(c,"NO COVER",coverX+89,coverY+98,20,MUTED,medium,Paint.Align.CENTER);
     label(c,"AVAILABLE",coverX+89,coverY+127,20,MUTED,medium,Paint.Align.CENTER);
   }
 }
 void paintCase(Canvas c,float x,float y,float[] face){
   p.setColor(0x7500030c);rr.set(x-21,y+188,x+230,y+218);c.drawOval(rr,p);
   p.setColor(0xff314a6a);Path spine=new Path();spine.moveTo(x,y+6);spine.lineTo(x+15,y);spine.lineTo(x+193,y+12);spine.lineTo(x+193,y+187);spine.lineTo(x+181,y+194);spine.lineTo(x+181,y+17);spine.close();c.drawPath(spine,p);
   Path q=new Path();q.moveTo(face[0],face[1]);for(int j=2;j<8;j+=2)q.lineTo(face[j],face[j+1]);q.close();
   p.setShader(new LinearGradient(x,y,x+181,y+204,0xff293c59,0xff0a152a,Shader.TileMode.CLAMP));c.drawPath(q,p);p.setShader(null);
   p.setColor(0xff54769b);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.6f);c.drawPath(q,p);p.setStyle(Paint.Style.FILL);
 }
 void paintStage(Canvas c){
   if(deviceKey(currentSystem)!=null){paintDeviceStage(c);return;}
   if(stage!=null){
    c.save();c.translate(HX,HY);c.scale(HS,HS);
    p.setAlpha(255);rr.set(0,0,1536,1024);c.drawBitmap(stage,null,rr,p);
    Game g=game(artIndex);Bitmap image=g==null||g.snap.isEmpty()?null:cache.get(g.snap);
    c.save();c.clipPath(clip);p.setColor(0xff061a25);c.drawRect(145,245,826,750,p);
    if(image!=null)project(c,image,GLASS,true,1.38f);
    else if(g!=null&&g.snap.isEmpty())label(c,"NO PREVIEW AVAILABLE",480,492,35,0xffabdfff,medium,Paint.Align.CENTER);
    p.setShader(new LinearGradient(0,247,0,741,new int[]{0x44061827,0x0010192e,0x00000000,0x67010b15},new float[]{0,.19f,.74f,1f},Shader.TileMode.CLAMP));
    paintRect(c,145,243,831,751);p.setShader(null);
    p.setColor(0x13000000);p.setStrokeWidth(1.25f);
    for(int y=269;y<=734;y+=5)c.drawLine(145,y,831,y,p);
    p.setStyle(Paint.Style.STROKE);p.setColor(0x5a00050a);p.setStrokeWidth(5.5f);c.drawPath(clip,p);p.setStyle(Paint.Style.FILL);
    c.restore();
    Bitmap cover=g==null||g.cover.isEmpty()?null:cache.get(g.cover);
    if(cover==null&&g!=null&&!g.thumb.isEmpty()&&!missing.contains(g.cover))cover=cache.get(g.thumb);
    if(cover!=null)project(c,cover,BOX,false,1.16f);
    else{
      Path frame=new Path();frame.moveTo(BOX[0],BOX[1]);for(int j=2;j<8;j+=2)frame.lineTo(BOX[j],BOX[j+1]);frame.close();
      c.save();c.clipPath(frame);p.setColor(0xff0a1d4e);c.drawRect(1037,463,1480,861,p);
      if(g!=null&&(g.cover.isEmpty()||missing.contains(g.cover))){label(c,"NO COVER",1255,632,33,0xffb8d5ff,medium,Paint.Align.CENTER);label(c,"AVAILABLE",1255,676,33,0xffb8d5ff,medium,Paint.Align.CENTER);}
      c.restore();
    }
    fade(c,0,923,1536,1024,0,923,0,1024,0x00071432,0xff071432);
    c.restore();
   }
 }
 void paintInfo(Canvas c){
   Game g=game(artIndex);if(g==null)return;
   String top=g.genre+(g.year.isEmpty()?"":(g.genre.isEmpty()?"":"  •  ")+g.year);
   if(top.isEmpty())top=DISPLAY[currentSystem];
   if(g.saved)top+="  •  SAVED GAME";
   label(c,top.toUpperCase(java.util.Locale.US),922,841,23,BLUE,medium,Paint.Align.LEFT);
   float titleSize=g.name.length()>32?46:54;
   ArrayList<String> n=wrap(g.name,880,titleSize,bold,2);
   float y=898;
   for(String line:n){label(c,line,922,y,titleSize,PAPER,bold,Paint.Align.LEFT);y+=titleSize+1;}
   float descY=Math.max(960,y+5);
   ArrayList<String> t=wrap(g.note,894,25,normal,2);
   for(String line:t){label(c,line,924,descY,25,MUTED,normal,Paint.Align.LEFT);descY+=32;}
 }
 void row(Canvas c,int i,int at){
   final float x=62,y=250+i*109,w=651,h=96;
   boolean hi=at==lib.index();
   if(hi&&!lib.alphabet()){
     p.setShader(new LinearGradient(x,y,x+w,y+h,0xff1c3b73,0xff0d2551,Shader.TileMode.CLAMP));
     round(c,x,y,x+w,y+h,15);p.setShader(null);
     stroke(c,x,y,x+w,y+h,15,0xff3b9bea,2);p.setColor(0xff5bccff);round(c,x,y+14,x+5,y+h-14,4);
   }else line(c,x+11,y+h+4,x+w-5,y+h+4,0xff1c2941,1);
   rr.set(x+19,y+10,x+145,y+86);
   p.setColor(0xff101b30);c.drawRoundRect(rr,7,7,p);
   Game g=game(at);
   Bitmap thumb=g.thumb.isEmpty()?null:cache.get(g.thumb);
   if(thumb!=null){
    Path crop=new Path();crop.addRoundRect(rr,7,7,Path.Direction.CW);
    c.save();c.clipPath(crop);drawFit(c,thumb,rr,false);c.restore();
   }else label(c,String.format(java.util.Locale.US,"%02d",at+1),x+82,y+58,25,MUTED,medium,Paint.Align.CENTER);
   float size=g.name.length()>33?29:g.name.length()>26?31:37;
   p.setTypeface(hi?bold:medium);p.setTextSize(size);
   String title=ell(g.name,g.saved?415:459);
   label(c,title,x+168,y+57,size,hi?PAPER:0xffdce6fa,hi?bold:medium,Paint.Align.LEFT);
   if(g.saved){p.setColor(0xff5bccff);c.drawCircle(x+w-26,y+h/2,6,p);}
 }
 void paintAlphabet(Canvas c){
   final float x=790;
   long now=android.os.SystemClock.uptimeMillis();
   float progress=waveProgress(now);
   float at=AlphabetWave.lerp(waveFrom,waveTo,progress);
   float power=AlphabetWave.lerp(strengthFrom,strengthTo,progress);
   float pulse=AlphabetWave.pulse((now-waveStart)/(float)AlphabetWave.MS);
   if(now-waveStart<AlphabetWave.MS)lettersLayer.postInvalidateOnAnimation();
   for(int i=0;i<26;i++){
     float d=i-at,heat=AlphabetWave.focusHeat(d,pulse)*power;
     float cy=AlphabetWave.center(i,at,power), size=AlphabetWave.size(d,power,pulse);
     boolean available=first(i)>=0;
     int base=available?0xffb6dfff:0xff7188a4;
     int color=blendColor(base,0xffa6eaff,(lib.alphabet()&&lib.cursor()==i)?Math.max(heat,.70f):heat);
     p.setTypeface(bold); p.setTextSize(size);
     float by=cy-(p.ascent()+p.descent())*.5f;
     if(heat>.30f){
       label(c,ALPHABET[i],x,by,size+3,Color.argb((int)(60*heat),23,109,245),bold,Paint.Align.CENTER);
     }
     label(c,ALPHABET[i],x,by,size,color,bold,Paint.Align.CENTER);
   }
   if(lib.alphabet()&&first(lib.cursor())<0)label(c,"No games at "+(char)('A'+lib.cursor()),790,1032,18,MUTED,medium,Paint.Align.CENTER);
 }
 int blendColor(int a,int b,float t){return Color.rgb((int)AlphabetWave.lerp(Color.red(a),Color.red(b),t),(int)AlphabetWave.lerp(Color.green(a),Color.green(b),t),(int)AlphabetWave.lerp(Color.blue(a),Color.blue(b),t));}
 void project(Canvas c,Bitmap bitmap,float[] dest,boolean fullscreen,float faceRatio){
   float w=bitmap.getWidth(),h=bitmap.getHeight();
   Bitmap b=bitmap;float l=0,t=0,r=w,bb=h;
   if(fullscreen){
     if(w/h>faceRatio){float cut=(w-h*faceRatio)/2;l=cut;r=w-cut;}
     else{float cut=(h-w/faceRatio)/2;t=cut;bb=h-cut;}
   }
   float[] target=dest;
   if(!fullscreen){
    float a=w/h;float wu=Math.min(1,a/faceRatio),hu=Math.min(1,faceRatio/a);
    target=new float[8];float lj=(1-wu)/2,rj=1-lj,tj=(1-hu)/2,bj=1-tj;
    quadAt(dest,target,0,lj,tj);quadAt(dest,target,2,rj,tj);quadAt(dest,target,4,rj,bj);quadAt(dest,target,6,lj,bj);
   }
   src[0]=l;src[1]=t;src[2]=r;src[3]=t;src[4]=r;src[5]=bb;src[6]=l;src[7]=bb;
   m.reset();if(!m.setPolyToPoly(src,0,target,0,4))return;
   Path q=new Path();q.moveTo(target[0],target[1]);for(int j=2;j<8;j+=2)q.lineTo(target[j],target[j+1]);q.close();
   c.save();c.clipPath(q);p.setAlpha(255);c.drawBitmap(b,m,p);c.restore();
 }
 static void quadAt(float[] d,float[] a,int at,float u,float v){for(int j=0;j<2;j++)a[at+j]=(1-v)*(d[j]+u*(d[j+2]-d[j]))+v*(d[j+6]+u*(d[j+4]-d[j+6]));}
 void drawFit(Canvas c,Bitmap b,RectF f,boolean fill){
   float k=fill?Math.max(f.width()/b.getWidth(),f.height()/b.getHeight()):Math.min(f.width()/b.getWidth(),f.height()/b.getHeight());
   float w=k*b.getWidth(),h=k*b.getHeight();RectF t=new RectF(f.centerX()-w/2,f.centerY()-h/2,f.centerX()+w/2,f.centerY()+h/2);
   p.setAlpha(255);c.drawBitmap(b,null,t,p);
 }
 String ell(String s,float max){if(p.measureText(s)<=max)return s;int n=Math.min(s.length(),p.breakText(s,true,max-p.measureText("…"),null));return s.substring(0,Math.max(0,n)).trim()+"…";}
 ArrayList<String> wrap(String text,float max,float size,Typeface font,int cap){
   p.setTypeface(font);p.setTextSize(size);ArrayList<String> result=new ArrayList<>();
   String rest=text.trim();
   while(!rest.isEmpty()&&result.size()<cap){
    if(result.size()+1==cap){result.add(ell(rest,max));break;}
    if(p.measureText(rest)<=max){result.add(rest);break;}
    int n=Math.max(1,p.breakText(rest,true,max,null)),q=rest.lastIndexOf(' ',Math.min(n,rest.length()-1));
    if(q>0)n=q;result.add(rest.substring(0,n).trim());rest=rest.substring(n).trim();
   }return result;
 }
 void label(Canvas c,String s,float x,float y,float size,int color,Typeface face,Paint.Align a){p.setShader(null);p.setTypeface(face);p.setTextSize(size);p.setTextAlign(a);p.setColor(color);p.setStyle(Paint.Style.FILL);c.drawText(s,x,y,p);}
 void round(Canvas c,float l,float t,float r,float b,float rad){rr.set(l,t,r,b);p.setStyle(Paint.Style.FILL);c.drawRoundRect(rr,rad,rad,p);}
 void stroke(Canvas c,float l,float t,float r,float b,float rad,int color,float w){rr.set(l,t,r,b);p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(w);c.drawRoundRect(rr,rad,rad,p);p.setStyle(Paint.Style.FILL);}
 void paintRect(Canvas c,float l,float t,float r,float b){p.setStyle(Paint.Style.FILL);c.drawRect(l,t,r,b,p);}
 void fade(Canvas c,float l,float t,float r,float b,float x,float y,float xx,float yy,int a,int z){p.setShader(new LinearGradient(x,y,xx,yy,a,z,Shader.TileMode.CLAMP));paintRect(c,l,t,r,b);p.setShader(null);}
 void line(Canvas c,float x,float y,float xx,float yy,int color,float w){p.setColor(color);p.setStrokeWidth(w);c.drawLine(x,y,xx,yy,p);}
 @Override public boolean onTouchEvent(MotionEvent e){
   if(e.getAction()==MotionEvent.ACTION_DOWN){downX=e.getX();downY=e.getY();return true;}
   if(e.getAction()==MotionEvent.ACTION_UP){
    float x=(e.getX()-ox)/s,y=(e.getY()-oy)/s,dy=(e.getY()-downY)/s;
    if(x<150&&y<110){if(exit!=null)exit.run();return true;}
    if(Math.abs(dy)>45){move(dy<0?1:-1,false);return true;}
    if(x>=741&&x<=840&&y>=244&&y<1005){int k=Math.max(0,Math.min(25,Math.round((y-255)/29f)));if(lib.alphabet())lib.moveAlphabet(k-lib.cursor());else lib.enterAlphabet(k);left();return true;}
    if(lib.alphabet())left();
    if(x>=62&&x<713&&y>=250&&y<1008){
      int at=top()+Math.min(ROWS-1,(int)(y-250)/109);if(at==lib.index())ok();else if(at<total())move(at-lib.index(),false);
    }else if(x>900&&y>240&&y<1020)ok();
    return true;
   }
   return true;
 }
}
