package tv.onnow.rail;
import android.graphics.*;
import android.os.Looper;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import java.io.*;
import java.nio.file.Files;
import java.util.ArrayList;
import static org.junit.Assert.*;

/** Not shipped: draws the real menu code on this computer with the real library, and walks it with the remote's buttons. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=33)
public class ShotTest {
 final ArrayList<String> log=new ArrayList<>();
 ArcadeMenu menu;
 void idle(int ms) throws Exception{for(int t=0;t<ms;t+=20){Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20));Thread.sleep(20);}Shadows.shadowOf(Looper.getMainLooper()).idle();}
 void fit(){}
 void shot(String name) throws Exception{
   fit();Bitmap b=Bitmap.createBitmap(1920,1080,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);
   if(!menu.library.active()){try(InputStream i=menu.getContext().getAssets().open("arcade/"+ArcadeMenu.FILES[menu.state.selected()])){Bitmap bg=BitmapFactory.decodeStream(i);c.drawBitmap(bg,0,0,null);}
     menu.hud.draw(c);}
   else{menu.library.artLayer.draw(c);menu.library.rowsLayer.draw(c);menu.library.lettersLayer.draw(c);}
   if(menu.veil.getVisibility()==View.VISIBLE)menu.veil.draw(c);
   org.robolectric.shadows.ShadowCanvas sc=Shadows.shadowOf(c);StringBuilder o=new StringBuilder("== "+name+"\n");
   for(int i=0;i<sc.getTextHistoryCount();i++){org.robolectric.shadows.ShadowCanvas.TextHistoryEvent e=sc.getDrawnTextEvent(i);o.append(String.format(java.util.Locale.US,"%5.0f,%5.0f  %s\n",e.x,e.y,e.text));}
   o.append(sc.getDescription().length()+" chars of drawing\n");
   try(Writer w=new FileWriter("/tmp/railshot/out/walk.txt",true)){w.write(o.toString());}
 }
 @Test public void walk() throws Exception{
   new File("/tmp/railshot/out").mkdirs();new File("/tmp/railshot/out/walk.txt").delete();
   menu=new ArcadeMenu(org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().get(),new ArcadeMenu.Host(){
     public InputStream open(String url) throws IOException{
       if(url.startsWith("http")){java.net.HttpURLConnection c=(java.net.HttpURLConnection)new java.net.URL(url).openConnection();c.setConnectTimeout(8000);c.setReadTimeout(20000);return c.getInputStream();}
       throw new FileNotFoundException(url);}
     public void play(String id,boolean resume){log.add("play "+id+" "+resume);}
     public void warm(String id){log.add("warm "+id);}
     public void look(String sys){log.add("look "+sys);}
     public void failed(){log.add("failed");}
   });
   ((android.app.Activity)menu.getContext()).setContentView(menu,new android.view.ViewGroup.LayoutParams(1920,1080));idle(100);
   // The start screen waits for its host, then leaves by itself.
   final boolean[] ready={false},gone={false};
   RetroLoadingView intro=new RetroLoadingView(menu.getContext(),new RetroLoadingView.Readiness(){public boolean firstFrame(){return ready[0];}public boolean surfaceStarted(){return true;}},new Runnable(){public void run(){gone[0]=true;}});
   Bitmap ib=Bitmap.createBitmap(1920,1080,Bitmap.Config.ARGB_8888);intro.layout(0,0,1920,1080);
   {Canvas ic=new Canvas(ib);intro.draw(ic);org.robolectric.shadows.ShadowCanvas sc=Shadows.shadowOf(ic);StringBuilder o=new StringBuilder("== 00-intro\n");for(int i=0;i<sc.getTextHistoryCount();i++)o.append(sc.getDrawnTextEvent(i).text).append("\n");try(Writer w=new FileWriter("/tmp/railshot/out/walk.txt",true)){w.write(o.toString());}}
   for(int i=0;i<30;i++){intro.draw(new Canvas(ib));idle(40);}
   assertFalse("the start screen waits",gone[0]);
   ready[0]=true;
   for(int i=0;i<120&&!gone[0];i++){intro.draw(new Canvas(ib));idle(40);}
   assertTrue("the start screen leaves once the menu is ready",gone[0]);
   assertFalse(menu.drawn());
   Bitmap qr=Bitmap.createBitmap(33,33,Bitmap.Config.RGB_565);qr.eraseColor(Color.WHITE);for(int i=0;i<33*33;i+=2)if((i*7919)%5<2)qr.setPixel(i%33,i/33,Color.BLACK);
   menu.setQr(qr);
   menu.setGames(new String(Files.readAllBytes(new File("/tmp/railshot/games.json").toPath()),"UTF-8"));idle(300);
   assertEquals(326,menu.library.count(0));assertEquals(1,menu.library.count(4));assertEquals(0,menu.library.count(8));
   shot("01-rail-snes");
   menu.pad(6,false);idle(400);assertEquals(8,menu.state.selected());shot("02-rail-arcade");
   menu.pad(8,false);idle(100);assertFalse("empty console must not open",menu.library.active());
   menu.pad(6,false);idle(400);menu.players(2);shot("03-rail-n64");
   assertFalse(menu.back());
   menu.pad(7,false);menu.pad(7,false);idle(400);assertEquals(0,menu.state.selected());
   menu.pad(8,false);idle(4000);assertTrue(menu.library.active());assertTrue(log.contains("look snes"));shot("04-library-top");
   for(int i=0;i<5;i++)menu.pad(5,false);idle(3000);assertEquals(5,menu.library.lib.index());shot("05-library-row5");
   for(int i=0;i<60;i++)menu.pad(5,true);idle(3000);assertEquals(65,menu.library.lib.index());shot("06-library-held");
   menu.pad(4,false);idle(200);
   for(int i=0;i<400;i++)menu.pad(5,true);idle(2500);assertEquals("held Down stops at the end",325,menu.library.lib.index());shot("07-library-end");
   menu.pad(5,false);idle(2500);assertEquals("a single press wraps",0,menu.library.lib.index());
   menu.pad(7,false);idle(40);assertTrue(menu.library.lib.alphabet());shot("08-alphabet-mid-wave");
   for(int i=0;i<12;i++)menu.pad(5,false);idle(300);shot("09-alphabet-M");
   menu.pad(8,false);idle(3000);assertFalse(menu.library.lib.alphabet());
   GameLibraryView.Game g=menu.library.game(menu.library.lib.index());assertEquals(12,g.letter);shot("10-library-M");
   menu.pad(11,false);idle(100);assertEquals(13,menu.library.game(menu.library.lib.index()).letter);
   menu.pad(10,false);idle(100);assertEquals(12,menu.library.game(menu.library.lib.index()).letter);
   String id=menu.library.game(menu.library.lib.index()).id;boolean saved=menu.library.game(menu.library.lib.index()).saved;
   menu.pad(8,false);assertTrue(log.contains("play "+id+" "+saved));
   menu.loading("Loading "+g.name+"…");idle(50);shot("11-loading");
   menu.pad(5,false);assertEquals(id,menu.library.game(menu.library.lib.index()).id);assertTrue(menu.back());
   menu.loading(null);
   menu.setGames(new String(Files.readAllBytes(new File("/tmp/railshot/games.json").toPath()),"UTF-8"));idle(300);
   assertEquals("a refreshed list keeps the game",id,menu.library.game(menu.library.lib.index()).id);
   assertTrue(menu.back());assertFalse(menu.library.active());assertEquals(0,menu.state.selected());assertTrue(log.contains("look "));
   menu.focus("nova");idle(2500);assertTrue(menu.library.active());assertEquals(4,menu.state.selected());assertEquals("nova",menu.library.game(menu.library.lib.index()).id);shot("12-return-to-nes-game");
   assertTrue(menu.back());menu.pad(7,false);idle(400);assertEquals(5,menu.state.selected());shot("13-rail-gba");
   // The live library: Game Boy Advance, Game Boy and Arcade show the machine itself.
   menu.setGames(new String(Files.readAllBytes(new File("/tmp/railshot/games-live.json").toPath()),"UTF-8"));idle(300);
   int[] ids={5,6,8};String[] sys={"gba","gb","arcade"};
   for(int n=0;n<3;n++){
     while(menu.library.active())menu.back();
     while(menu.state.selected()!=ids[n]){menu.pad(7,false);idle(260);}
     int total=menu.library.count(ids[n]);assertTrue(sys[n]+" has games",total>20);
     log.clear();menu.pad(8,false);idle(6000);assertTrue(menu.library.active());assertTrue(log.contains("look "+sys[n]));
     assertNotNull("machine picture for "+sys[n],menu.library.device);assertEquals(GameLibraryView.deviceKey(ids[n]),menu.library.deviceName);
     shot("20-"+sys[n]+"-top");
     long t0=System.nanoTime();for(int i=0;i<40;i++)menu.pad(5,true);long held=(System.nanoTime()-t0)/1000000;idle(5000);
     assertEquals(Math.min(40,total-1),menu.library.lib.index());assertEquals("art follows after a held scroll",menu.library.lib.index(),menu.library.artIndex);
     GameLibraryView.Game dg=menu.library.game(menu.library.lib.index());
     log.add("held40 "+sys[n]+" "+held+"ms snap="+(menu.library.cache.get(dg.snap)!=null)+" cover="+(menu.library.cache.get(dg.cover)!=null));
     shot("21-"+sys[n]+"-row40");
     menu.pad(7,false);idle(60);assertTrue(menu.library.lib.alphabet());for(int i=0;i<3;i++)menu.pad(5,false);idle(300);menu.pad(8,false);idle(3000);assertFalse(menu.library.lib.alphabet());
     shot("22-"+sys[n]+"-after-az");
     dg=menu.library.game(menu.library.lib.index());menu.pad(8,false);assertTrue(log.contains("play "+dg.id+" "+dg.saved));
     assertTrue(menu.back());assertFalse(menu.library.active());
   }
   // A console with the CRT still gets the CRT.
   while(menu.state.selected()!=0){menu.pad(7,false);idle(260);}
   menu.pad(8,false);idle(3000);assertNotNull(menu.library.stage);shot("23-snes-crt");
   assertFalse(log.contains("failed"));
   System.out.println("WALK OK "+log);
 }
}
