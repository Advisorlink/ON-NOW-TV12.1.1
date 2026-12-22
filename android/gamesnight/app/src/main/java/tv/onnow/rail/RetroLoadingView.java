package tv.onnow.rail;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import android.view.MotionEvent;
import java.io.InputStream;

/** Lightweight start overlay. Only runs until the first actual rail frame. */
public final class RetroLoadingView extends View {
 public interface Readiness {boolean firstFrame();boolean surfaceStarted();}
 private final Readiness ready;private final Runnable done;
 private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
 private final RectF rr=new RectF();private final Path outline=new Path();
 private final Bitmap mario,sonic,alex,brand;
 private final long start=SystemClock.uptimeMillis();
 private long first=-1;private float progress=.06f;private boolean finished=false;
 private final Typeface bold=Typeface.create("sans-serif-medium",Typeface.BOLD);
 public RetroLoadingView(Context c,Readiness ready,Runnable done){
  super(c);this.ready=ready;this.done=done;setClickable(true);setFocusable(false);
  mario=load("mario.jpg");sonic=load("sonic.jpg");alex=load("alex.jpg");brand=load("brand.png");
  setContentDescription("On Now Retro Arcade loading");
 }
 private Bitmap load(String name){try(InputStream i=getContext().getAssets().open("arcade/loading/"+name)){BitmapFactory.Options o=new BitmapFactory.Options();o.inPreferredConfig=name.endsWith(".png")?Bitmap.Config.ARGB_8888:Bitmap.Config.RGB_565;return BitmapFactory.decodeStream(i,null,o);}catch(Exception err){return null;}}
 private void fill(Canvas c,float l,float t,float r,float b,int color,float rad){p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.FILL);rr.set(l,t,r,b);c.drawRoundRect(rr,rad,rad,p);}
 private void title(Canvas c,String s,float x,float y,float size,int color){p.setShader(null);p.setTypeface(bold);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(size);p.setColor(color);c.drawText(s,x,y,p);}
 private void card(Canvas c,Bitmap image,float x,float y,float w,float h,float tilt,float t,int tint){
  if(image==null)return;
  c.save();c.translate(x,y);c.rotate(tilt,w/2,h/2);
  p.setColor(0x90357dff);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(19);rr.set(-5,-5,w+5,h+5);c.drawRoundRect(rr,33,33,p);
  fill(c,0,0,w,h,0xff142a4d,25);
  c.save();rr.set(5,5,w-5,h-5);outline.reset();outline.addRoundRect(rr,22,22,Path.Direction.CW);c.clipPath(outline);
  float zoom=Math.max((w-10)/image.getWidth(),(h-10)/image.getHeight())*1.02f,iw=image.getWidth()*zoom,ih=image.getHeight()*zoom;
  rr.set(w/2-iw/2+2*(float)Math.sin(t),h/2-ih/2,w/2+iw/2+2*(float)Math.sin(t),h/2+ih/2);
  p.setAlpha(255);p.setStyle(Paint.Style.FILL);c.drawBitmap(image,null,rr,p);
  p.setShader(new LinearGradient(0,0,0,h,new int[]{0x00102040,0x00102040,0xa0081020},new float[]{0,.55f,1},Shader.TileMode.CLAMP));c.drawRect(0,0,w,h,p);p.setShader(null);c.restore();
  p.setStrokeWidth(3);p.setStyle(Paint.Style.STROKE);p.setColor(tint);rr.set(0,0,w,h);c.drawRoundRect(rr,25,25,p);p.setStyle(Paint.Style.FILL);c.restore();
 }
 @Override protected void onDraw(Canvas c){
  if(finished)return;long now=SystemClock.uptimeMillis();float age=(now-start)/1000f;
  if(ready.firstFrame()&&first<0)first=now;
  // No percentage or false completion: readiness must come from the renderer.
  float target=first>=0?1:ready.surfaceStarted()?.68f:.25f;
  progress+=(target-progress)*.14f;
  c.drawColor(0xff030817);float s=Math.min(getWidth()/1920f,getHeight()/1080f);if(s<=0)return;
  c.save();c.translate((getWidth()-1920*s)/2,(getHeight()-1080*s)/2);c.scale(s,s);c.clipRect(0,0,1920,1080);
  p.setShader(new LinearGradient(0,0,0,1080,new int[]{0xff03112d,0xff092451,0xff060b21},new float[]{0,.52f,1},Shader.TileMode.CLAMP));c.drawRect(0,0,1920,1080,p);
  p.setShader(new RadialGradient(960,480,790,new int[]{0x844a7bff,0x00061a43},new float[]{0,1},Shader.TileMode.CLAMP));c.drawRect(0,0,1920,1080,p);p.setShader(null);
  // Neon floor lines and drifting sparks, not fake game-loading percentage.
  p.setStrokeWidth(2);
  for(int n=-7;n<=7;n++){p.setColor(0x345799ff);c.drawLine(960+n*37,692,960+n*235,1080,p);}
  for(int n=0;n<8;n++){float y=710+n*n*7.9f;p.setColor(0x2351a7fb);c.drawLine(0,y,1920,y,p);}
  for(int n=0;n<34;n++){float x=(n*131+age*(22+(n%5)*16))%1920,y=170+(n*95)%520;float alpha=.35f+.25f*(float)Math.sin(age*3+n);p.setColor(Color.argb((int)(Math.max(.12f,alpha)*255),65,166,255));c.drawCircle(x,y,2+n%4,p);}
  if(brand!=null){float bw=648,bh=bw*brand.getHeight()/brand.getWidth();rr.set(960-bw/2,55,960+bw/2,55+bh);p.setAlpha(255);c.drawBitmap(brand,null,rr,p);}
  else title(c,"ON NOW  /  RETRO ARCADE",960,173,66,0xfff4faff);
  float enter=Math.min(1,age*3.2f),ease=1-(1-enter)*(1-enter)*(1-enter);
  card(c,mario,150-90*(1-ease),309+(float)Math.sin(age*4)*8,520,362,-5,age,0xff53bfff);
  card(c,alex,700,282-85*(1-ease)+(float)Math.sin(age*4+.7)*7,520,390,0,age,0xffffc35d);
  card(c,sonic,1250+90*(1-ease),309+(float)Math.sin(age*4+1.4)*8,520,362,5,age,0xff53bfff);
  // Baton travels above the loading track; each lit pixel leads into the next world.
  float left=420,right=1500,y=806,head=left+(right-left)*progress;
  fill(c,left-7,y-7,right+7,y+31,0x403a8bff,21);
  fill(c,left,y,right,y+24,0xff142542,12);
  p.setShader(new LinearGradient(left,y,right,y+24,0xff1365ff,0xff61d5ff,Shader.TileMode.CLAMP));rr.set(left,y,head,y+24);c.drawRoundRect(rr,12,12,p);p.setShader(null);
  for(int i=1;i<=12;i++){float x=head-i*15;if(x<left)break;float yy=y+12+(float)Math.sin(age*10-i*.7)*18;p.setColor(Color.argb(180-i*11,110,220,255));c.drawRect(x-2,yy-2,x+3,yy+3,p);}
  float hop=(float)Math.sin(age*8)*6;
  c.save();c.translate(head,y-17+hop);c.rotate(-18);p.setColor(0x554ad5ff);c.drawCircle(0,0,36,p);fill(c,-28,-8,28,8,0xff86e7ff,7);fill(c,-7,-6,15,6,0xfff4fcff,4);c.restore();
  title(c,first>=0?"READY TO PLAY":"LOADING GAMES",960,911,30,0xfff2f7ff);
  title(c,first>=0?"Opening Retro Arcade":age>8?"Still loading the console browser…":"Nine systems, one arcade",960,958,21,0xff92b5db);
  c.restore();
  if(first>=0&&now-start>=820&&progress>=.97f){finished=true;animate().alpha(0).setDuration(170).withEndAction(done).start();return;}
  postInvalidateDelayed(32);
 }
 @Override public boolean onTouchEvent(MotionEvent event){return true;}
 @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();for(Bitmap b:new Bitmap[]{mario,sonic,alex,brand})if(b!=null&&!b.isRecycled())b.recycle();}
}
