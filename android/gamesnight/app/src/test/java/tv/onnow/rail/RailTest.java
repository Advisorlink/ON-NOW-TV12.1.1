package tv.onnow.rail;
import org.junit.Test;
import static org.junit.Assert.*;

public class RailTest {
 @Test public void railWrapsAndKeepsItsPlace(){
  RailState s=new RailState();
  assertEquals(0,s.selected());
  for(int i=1;i<=RailState.COUNT;i++){assertTrue(s.move(1));assertEquals(i%RailState.COUNT,s.selected());}
  assertTrue(s.move(-1));assertEquals(RailState.COUNT-1,s.selected());
  s.open();assertFalse(s.move(1));assertEquals(RailState.COUNT-1,s.selected());
  assertTrue(s.back());assertFalse(s.back());
  s.select(7);assertEquals(7,s.selected());
  assertEquals(RailState.COUNT,ArcadeMenu.SYS.length);assertEquals(RailState.COUNT,ArcadeMenu.FILES.length);assertEquals(RailState.COUNT,ArcadeMenu.NAMES.length);
  assertEquals(RailState.COUNT,ArcadeMenu.QR.length);assertEquals(RailState.COUNT,GameLibraryView.DISPLAY.length);assertEquals(RailState.COUNT,GameLibraryView.DECK.length);
  assertEquals(6,ArcadeMenu.system("gbc"));assertEquals(3,ArcadeMenu.system("gg"));assertEquals(7,ArcadeMenu.system("n64"));assertEquals(-1,ArcadeMenu.system("ps1"));
 }
 @Test public void libraryMovesAndBacksOutInOrder(){
  LibraryState s=new LibraryState();assertFalse(s.active());
  s.enter(0);assertTrue(s.active());assertEquals(0,s.index());
  assertTrue(s.move(-1,40,true));assertEquals(39,s.index());assertTrue(s.move(1,40,true));assertEquals(0,s.index());
  assertFalse(s.move(-1,40,false));assertTrue(s.move(5,40,false));assertEquals(5,s.index());
  assertFalse(s.move(1,0,true));
  assertTrue(s.enterAlphabet(3));assertFalse(s.move(1,40,true));
  assertTrue(s.moveAlphabet(40));assertEquals(25,s.cursor());assertFalse(s.moveAlphabet(1));
  assertTrue(s.commit(6));assertEquals(6,s.index());
  assertTrue(s.enterAlphabet(4));assertTrue(s.commit(-1));assertEquals(6,s.index());
  assertTrue(s.enterAlphabet(0));assertFalse(s.back());assertTrue(s.active());assertFalse(s.alphabet());
  assertTrue(s.back());assertFalse(s.active());
  s.enter(7);assertEquals(0,s.index());s.enter(0);assertEquals(6,s.index());
 }
 @Test public void alphabetWave(){
  assertEquals(45f,AlphabetWave.size(0,1),0f);assertEquals(23f,AlphabetWave.size(0,0),0f);
  for(int i=-25;i<=25;i++)if(i!=0)assertEquals(23f,AlphabetWave.size(i,1),0f);
  assertTrue(AlphabetWave.size(1,1,AlphabetWave.pulse(.5f))>23);
  for(int k=0;k<=250;k++)for(int v=0;v<=10;v++)for(int i=0;i<25;i++){
   float sep=AlphabetWave.center(i+1,k/10f,v/10f)-AlphabetWave.center(i,k/10f,v/10f);assertTrue(sep>=23f&&sep<=42f);}
 }
 @Test public void sortKeys(){
  assertEquals("ZELDA: A LINK TO THE PAST",GameLibraryView.sortKey("The Legend of Zelda: A Link to the Past"));
  assertEquals("ADDAMS FAMILY",GameLibraryView.sortKey("The Addams Family"));
  GameLibraryView.Game g=new GameLibraryView.Game("a","1942","","","","","","",false);assertEquals(-1,g.letter);
  assertEquals(15,new GameLibraryView.Game("b","Pokémon Red","","","","","","",false).letter);
 }
}
