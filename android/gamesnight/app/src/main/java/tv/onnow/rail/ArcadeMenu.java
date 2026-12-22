package tv.onnow.rail;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.*;
import android.opengl.*;
import android.view.*;
import android.widget.FrameLayout;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.*;
import java.util.ArrayList;
import java.util.concurrent.*;

/** The approved v6 console rail and game library, hosted inside Retro Arcade and bound to its real games, QR code and controllers. */
public final class ArcadeMenu extends FrameLayout {
 public interface Host {
   InputStream open(String url) throws IOException;
   void play(String id,boolean resume);
   void warm(String id);
   /** Which console's list is on screen ("" on the rail): connected phones show that console's controller. */
   void look(String sys);
   /** The rail could not be drawn on this box. */
   void failed();
 }
 static final String[] SYS={"snes","md","atari","sms","nes","gba","gb","n64","arcade"};
 static final String[] FILES={"01-Super-Nintendo.jpg","02-Sega-Mega-Drive.jpg","03-Atari-2600.jpg","04-Sega-Master-System.jpg","05-Nintendo-NES.jpg","06-Game-Boy-Advance.jpg","07-Game-Boy.jpg","08-Nintendo-64.jpg","09-Arcade.jpg"};
 static final String[] NAMES={"Super Nintendo","Sega Mega Drive","Atari 2600","Sega Master System","Nintendo Entertainment System","Game Boy Advance","Game Boy","Nintendo 64","Arcade"};
 static final int[][] QR={{144,269,209},{145,269,208},{144,267,210},{146,268,206},{149,270,203},{146,269,208},{151,273,210},{145,269,208},{145,269,208}};
 static final int WHITE=0xfff4faff;
 /** Sister consoles share a tile: Game Boy Color sits with Game Boy, Game Gear with Master System. */
 static int system(String sys){
   if("gbc".equals(sys))sys="gb";else if("gg".equals(sys))sys="sms";
   for(int i=0;i<SYS.length;i++)if(SYS[i].equals(sys))return i;
   return -1;
 }
 final Host host;
 final Handler ui=new Handler(Looper.getMainLooper());
 final RailState state=new RailState();
 final ExecutorService fetch=Executors.newSingleThreadExecutor();
 final GLSurfaceView surface; final Hud hud; final Art renderer; final GameLibraryView library; final Veil veil; RetroLoadingView intro;
 volatile float phase=0; float startPhase; int logical=0;
 long started=-1; volatile int shown=0;
 Bitmap qr; int players; String busy;
 public ArcadeMenu(Context c,final Host h){
   super(c); host=h; setBackgroundColor(0xff030821);
   surface=new GLSurfaceView(c); surface.setEGLContextClientVersion(2);
   surface.setEGLConfigChooser(8,8,8,0,16,0); surface.setPreserveEGLContextOnPause(true);
   renderer=new Art(); surface.setRenderer(renderer); surface.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
   addView(surface,new FrameLayout.LayoutParams(-1,-1));
   hud=new Hud(c); addView(hud,new FrameLayout.LayoutParams(-1,-1));
   library=new GameLibraryView(c,new GameLibraryView.Host(){
     public InputStream open(String url) throws IOException{return h.open(url);}
     public void play(String id,boolean resume){if(busy==null)h.play(id,resume);}
     public void warm(String id){h.warm(id);}
   });
   addView(library,new FrameLayout.LayoutParams(-1,-1));
   library.exit=new Runnable(){public void run(){back();}};
   library.error=new Runnable(){public void run(){host.failed();}};
   veil=new Veil(c); veil.setVisibility(GONE); addView(veil,new FrameLayout.LayoutParams(-1,-1));
   // The start screen stays only until the rail has drawn; it never waits on a rail that cannot draw or is covered by a game list.
   final long born=SystemClock.uptimeMillis();
   try{
     intro=new RetroLoadingView(c,new RetroLoadingView.Readiness(){
       public boolean firstFrame(){return renderer.firstFrameDrawn||renderer.broken||library.active()||SystemClock.uptimeMillis()-born>12000;}
       public boolean surfaceStarted(){return renderer.surfaceStarted;}
     },new Runnable(){public void run(){if(intro!=null){removeView(intro);intro=null;}}});
     addView(intro,new FrameLayout.LayoutParams(-1,-1));
   }catch(Throwable t){intro=null;}
   load(0);
 }
 /** The whole library as the box serves it (games.json). Safe from any thread. */
 public void setGames(String json){
   @SuppressWarnings("unchecked") final ArrayList<GameLibraryView.Game>[] next=new ArrayList[RailState.COUNT];
   for(int i=0;i<next.length;i++)next[i]=new ArrayList<>();
   try{
     JSONArray all=new JSONArray(json);
     for(int i=0;i<all.length();i++){
       JSONObject g=all.optJSONObject(i);if(g==null)continue;
       int id=system(g.optString("sys"));String key=g.optString("id"),title=g.optString("title").trim();
       if(id<0||key.isEmpty()||title.isEmpty()||g.optBoolean("hidden"))continue;
       String cover=text(g,"cover"),thumb=text(g,"thumb"),by=text(g,"by");
       if(cover.isEmpty()&&!by.isEmpty())cover="art/cov-"+key+".jpg";
       if(thumb.isEmpty())thumb=cover;
       next[id].add(new GameLibraryView.Game(key,title,text(g,"genre"),text(g,"year"),by.isEmpty()?text(g,"maker"):"Homebrew  •  "+by,cover,thumb,text(g,"snap"),g.optBoolean("saved")));
     }
   }catch(Exception e){return;}
   ui.post(new Runnable(){public void run(){library.catalogue(next);hud.invalidate();}});
 }
 static String text(JSONObject g,String k){String v=g.isNull(k)?"":g.optString(k);return "null".equals(v)?"":v;}
 public void setQr(Bitmap b){qr=b;hud.invalidate();}
 public void players(int n){players=n;hud.invalidate();}
 /** Opens the library on a game (the one just played), on its own console. */
 public void focus(String game){
   for(int id=0;id<RailState.COUNT;id++)if(library.focus(id,game)){
     if(library.active())library.close();
     state.back();state.select(id);logical=id;phase=id;pendingIndex=id;hud.removeCallbacks(tick);load(id);
     state.open();library.enter(id);rail(false);host.look(SYS[id]);hud.invalidate();return;
   }
 }
 /** A line over the menu while a game is fetched and started; null takes it away. */
 public void loading(String text){busy=text;veil.setVisibility(text==null?GONE:VISIBLE);veil.invalidate();}
 public void onResume(){surface.onResume();surface.requestRender();}
 public void onPause(){surface.onPause();}
 public void dispose(){fetch.shutdownNow();library.dispose();}
 /** A button from the remote or a phone, numbered as on the pad: 0 B, 1 Y, 3 Start, 4 Up, 5 Down, 6 Left, 7 Right, 8 A, 10 L, 11 R. */
 public void pad(int k,boolean repeat){
   if(busy!=null||intro!=null)return;
   if(library.active()){
     switch(k){
       case 4:library.move(-1,!repeat);break;
       case 5:library.move(1,!repeat);break;
       case 6:if(!repeat)library.left();break;
       case 7:if(!repeat)library.right();break;
       case 8: case 3: case 1:if(!repeat)library.ok();break;
       case 0:if(!repeat)library.fresh();break;
       case 10:library.stepLetter(-1);break;
       case 11:library.stepLetter(1);break;
     }
     return;
   }
   switch(k){
     case 6:move(-1);break;
     case 7:move(1);break;
     case 8: case 3: case 1:if(!repeat)browse();break;
   }
 }
 /** Back: out of the alphabet, then out of the library; false on the rail, where Back leaves Retro Arcade. */
 public boolean back(){
   if(busy!=null)return true;
   if(library.active()){if(library.back()){state.back();rail(true);host.look("");hud.invalidate();}return true;}
   return false;
 }
 private void load(final int id){
   fetch.execute(new Runnable(){public void run(){
    if(pendingIndex!=id)return; Bitmap b=null;
    try(InputStream i=getContext().getAssets().open("arcade/"+FILES[id])){BitmapFactory.Options o=new BitmapFactory.Options();o.inPreferredConfig=Bitmap.Config.RGB_565; b=BitmapFactory.decodeStream(i,null,o);if(id==0&&b!=null)b=composeSnes(b);}
    catch(Throwable ignored){}
    if(b==null)return;
    final Bitmap f=b;
    ui.post(new Runnable(){public void run(){if(pendingIndex!=id){f.recycle();return;}
       renderer.submit(f,id); surface.requestRender();
    }});
   }});
 }
 Bitmap composeSnes(Bitmap base) throws IOException {
   try(InputStream heroIn=getContext().getAssets().open("arcade/snes-approved-reference.jpg")){
     Bitmap hero=BitmapFactory.decodeStream(heroIn);
     if(hero==null)return base;
     Bitmap result=base.copy(Bitmap.Config.ARGB_8888,true);
     Canvas canvas=new Canvas(result);
     Paint mask=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
     canvas.saveLayer(0,540,1920,840,null);
     canvas.drawBitmap(base,new Rect(0,690,1920,840),new Rect(0,540,1920,840),mask);
     mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
     mask.setShader(new LinearGradient(774,0,856,0,0x00000000,0xff000000,Shader.TileMode.CLAMP));
     canvas.drawRect(0,540,1920,840,mask);
     mask.setShader(new LinearGradient(0,540,0,595,0x00000000,0xff000000,Shader.TileMode.CLAMP));
     canvas.drawRect(0,540,1920,840,mask);
     canvas.restore();
     mask.setXfermode(null);mask.setShader(null);
     canvas.saveLayer(0,0,1920,612,null);
     canvas.drawBitmap(hero,null,new Rect(0,0,1920,1080),null);
     mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
     mask.setShader(new LinearGradient(788,0,900,0,0x00000000,0xff000000,Shader.TileMode.CLAMP));
     canvas.drawRect(0,0,1920,612,mask);
     mask.setShader(new LinearGradient(0,582,0,612,0xff000000,0x00000000,Shader.TileMode.CLAMP));
     canvas.drawRect(0,0,1920,612,mask);
     canvas.restore(); hero.recycle();base.recycle();return result;
   }
 }
 volatile int pendingIndex=0;
 final Runnable tick=new Runnable(){public void run(){
   float p=Math.min(1,(SystemClock.uptimeMillis()-started)/205f);float e=1-(1-p)*(1-p)*(1-p);
   phase=startPhase+(logical-startPhase)*e; surface.requestRender(); hud.invalidate();
   if(p<1)hud.postOnAnimation(this);
 }};
 void move(int d){if(!state.move(d))return;logical+=d;pendingIndex=state.selected();startPhase=phase;started=SystemClock.uptimeMillis();hud.removeCallbacks(tick);tick.run();load(pendingIndex);}
 void browse(){int id=state.selected();if(library.count(id)==0)return;state.open(); library.enter(id);rail(false);host.look(SYS[id]);}
 /** The 3D rail gives up its drawing surface while the game list covers it, so a game that starts has the box's graphics to itself. */
 void rail(boolean on){surface.setVisibility(on?VISIBLE:INVISIBLE);if(on)surface.requestRender();}
 /** The Game List button on a phone: from the rail it opens the highlighted console's list. */
 public void list(){if(busy==null&&intro==null&&!library.active())browse();}
 /** A game is on screen: let go of the pictures the list was holding. */
 public void rest(){library.cache.evictAll();}
 final class Veil extends View {
   final Paint p=new Paint(3);
   Veil(Context c){super(c);}
   @Override protected void onDraw(Canvas c){
     c.drawColor(0xd2050b18);if(busy==null)return;
     float k=Math.min(getWidth()/1920f,getHeight()/1080f);
     p.setTypeface(Typeface.create("sans-serif-medium",Typeface.BOLD));p.setTextAlign(Paint.Align.CENTER);p.setColor(WHITE);p.setTextSize(44*k);
     c.drawText(busy,getWidth()/2f,getHeight()/2f,p);
   }
   @Override public boolean onTouchEvent(MotionEvent e){return true;}
 }
 final class Hud extends View {
   final Paint p=new Paint(3);
   final Typeface B=Typeface.create("sans-serif-medium",Typeface.BOLD);
   final RectF rr=new RectF();
   float sx=1,offX,offY,downX;
   Hud(Context c){super(c);}
   void rect(Canvas c,float l,float t,float r,float b,float round,int color){rr.set(l,t,r,b);p.setColor(color);p.setStyle(Paint.Style.FILL);c.drawRoundRect(rr,round,round,p);}
   void border(Canvas c,float l,float t,float r,float b,float round,int color,float width){rr.set(l,t,r,b);p.setColor(color);p.setStrokeWidth(width);p.setStyle(Paint.Style.STROKE);c.drawRoundRect(rr,round,round,p);p.setStyle(Paint.Style.FILL);}
   void txt(Canvas c,String s,float x,float y,float size,Typeface face,int col){p.setTypeface(face);p.setTextSize(size);p.setColor(col);p.setTextAlign(Paint.Align.CENTER);p.setStyle(Paint.Style.FILL);c.drawText(s,x,y,p);}
   @Override protected void onDraw(Canvas c){try{paint(c);}catch(Throwable t){if(library.error!=null){library.error=null;ui.post(new Runnable(){public void run(){host.failed();}});}}}
   void paint(Canvas c){
     sx=Math.min(getWidth()/1920f,getHeight()/1080f);offX=(getWidth()-1920*sx)/2;offY=(getHeight()-1080*sx)/2;
     c.save();c.translate(offX,offY);c.scale(sx,sx);c.clipRect(0,0,1920,1080);
     int i=state.selected();
     int[] q=QR[shown];
     rect(c,q[0]+2,q[1]+2,q[0]+q[2]-2,q[1]+q[2]-2,15,0xffffffff);
     if(qr!=null){p.setColor(0xffffffff);p.setFilterBitmap(false);rr.set(q[0]+8,q[1]+8,q[0]+q[2]-8,q[1]+q[2]-8);c.drawBitmap(qr,null,rr,p);p.setFilterBitmap(true);}
     if(players>0){
       rect(c,1492,36,1863,84,24,0xdc08172f);border(c,1492,36,1863,84,24,0xff1d5b91,2);
       txt(c,players+(players==1?" controller connected":" controllers connected"),1677,68,22,B,0xffb9def6);
     }
     txt(c,NAMES[i],960,698,i==4?67:i==8?73:78,B,WHITE);
     int n=library.count(i);
     for(int width=22;width>=6;width-=4)
       border(c,717,721,1203,785,32,Color.argb((22-width)*2+14,16,100,249),width);
     rect(c,717,721,1203,785,32,0xff101e6b);
     border(c,717,721,1203,785,32,0xff58b8ff,4.4f);
     border(c,720,723,1200,783,31,0xff9ee5ff,1.2f);
     txt(c,n==0?"No games yet":"Browse "+n+(n==1?" game":" games")+"   ›",960,762,33,B,n==0?0xffa4c5e0:WHITE);
     c.restore();
   }
   @Override public boolean onTouchEvent(MotionEvent e){
    if(e.getAction()==MotionEvent.ACTION_DOWN){downX=e.getX();return true;}
    if(e.getAction()==MotionEvent.ACTION_UP){
     float x=(e.getX()-offX)/sx,y=(e.getY()-offY)/sx,dx=e.getX()-downX;
     if(Math.abs(dx)>55*sx){move(dx<0?1:-1);return true;}
     if(y>=705&&y<=790&&x>=680&&x<=1240){browse();return true;}
     if(y>800&&y<1020){if(x<680)move(x<300?-2:-1);else if(x>1240)move(x>1620?2:1);else browse();}
     return true;
    } return true;
   }
 }
 final class Art implements GLSurfaceView.Renderer {
  final FloatBuffer quad=buf(new float[]{-1,-1,0,1,1,-1,1,1,-1,1,0,0,1,1,1,0});
  final RailArt3D rail=new RailArt3D(getContext().getAssets());
  int width,height;int qProgram,texture;int posUv,tex,puv;
  Bitmap waiting;int waitingId; volatile boolean ready=false,broken=false,surfaceStarted=false,firstFrameDrawn=false;
  synchronized void submit(Bitmap bm,int id){if(waiting!=null)waiting.recycle(); waiting=bm;waitingId=id;}
  @Override public void onSurfaceCreated(javax.microedition.khronos.opengles.GL10 ignored,javax.microedition.khronos.egl.EGLConfig cfg){
    if(broken)return;
    try{
    int[] texs=new int[1]; GLES20.glGenTextures(1,texs,0);texture=texs[0];ready=false;
    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
    GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
    qProgram=program("attribute vec2 p;attribute vec2 u;varying vec2 uv;void main(){uv=u;gl_Position=vec4(p,0.,1.);}","precision mediump float;varying vec2 uv;uniform sampler2D image;void main(){gl_FragColor=texture2D(image,uv);}");
    posUv=GLES20.glGetAttribLocation(qProgram,"p");puv=GLES20.glGetAttribLocation(qProgram,"u");tex=GLES20.glGetUniformLocation(qProgram,"image");
    rail.init();surfaceStarted=true;
    }catch(Throwable t){broken=true;ui.post(new Runnable(){public void run(){host.failed();}});return;}
    ui.post(new Runnable(){public void run(){load(pendingIndex);}});
  }
  @Override public void onSurfaceChanged(javax.microedition.khronos.opengles.GL10 ignore,int w,int h){width=w;height=h;}
  @Override public void onDrawFrame(javax.microedition.khronos.opengles.GL10 ignore){
    GLES20.glClearColor(.012f,.024f,.065f,1);
    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);
    if(broken)return;
    int w=Math.min(width,Math.round(height*16f/9f)),h=Math.min(height,Math.round(width*9f/16f)),x=(width-w)/2,y=(height-h)/2;
    Bitmap bm;int p;
    synchronized(this){bm=waiting;p=waitingId;waiting=null;}
    if(bm!=null){
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture);GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,bm,0);
      bm.recycle();ready=true;shown=p;
      hud.postInvalidate();
    }
    GLES20.glDisable(GLES20.GL_DEPTH_TEST);
    GLES20.glViewport(x,y,w,h);
    if(ready){
     GLES20.glUseProgram(qProgram);
     GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture);GLES20.glUniform1i(tex,0);
     quad.position(0);GLES20.glVertexAttribPointer(posUv,2,GLES20.GL_FLOAT,false,16,quad);GLES20.glEnableVertexAttribArray(posUv);
     quad.position(2);GLES20.glVertexAttribPointer(puv,2,GLES20.GL_FLOAT,false,16,quad);GLES20.glEnableVertexAttribArray(puv);
     GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);
     GLES20.glDisableVertexAttribArray(posUv);GLES20.glDisableVertexAttribArray(puv);
    }
    rail.draw(phase);if(ready)firstFrameDrawn=true;
  }
 }
 static FloatBuffer buf(float[] values){return (FloatBuffer)ByteBuffer.allocateDirect(values.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(values).position(0);}
 static int shader(int type,String code){int s=GLES20.glCreateShader(type),ok[]=new int[1];GLES20.glShaderSource(s,code);GLES20.glCompileShader(s);GLES20.glGetShaderiv(s,GLES20.GL_COMPILE_STATUS,ok,0);if(ok[0]==0)throw new IllegalStateException(GLES20.glGetShaderInfoLog(s));return s;}
 static int program(String a,String b){
   int v=shader(GLES20.GL_VERTEX_SHADER,a),f=shader(GLES20.GL_FRAGMENT_SHADER,b),p=GLES20.glCreateProgram(),ok[]=new int[1];
   GLES20.glAttachShader(p,v);GLES20.glAttachShader(p,f);GLES20.glLinkProgram(p);GLES20.glGetProgramiv(p,GLES20.GL_LINK_STATUS,ok,0);
   GLES20.glDeleteShader(v);GLES20.glDeleteShader(f);if(ok[0]==0)throw new IllegalStateException(GLES20.glGetProgramInfoLog(p));return p;
 }
}
