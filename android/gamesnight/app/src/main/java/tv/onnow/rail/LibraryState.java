package tv.onnow.rail;
final class LibraryState {
 private final int[] last=new int[RailState.COUNT];
 private int system;
 private boolean open, alphabet;
 private int cursor;
 void enter(int id){system=id;open=true;alphabet=false;}
 boolean active(){return open;}
 int system(){return system;}
 int index(){return last[system];}
 int index(int id){return last[id];}
 void set(int id,int row){last[id]=Math.max(0,row);}
 boolean move(int change,int total,boolean wrap){
  if(!open||alphabet||total<=0||change==0)return false;
  int next=last[system]+change;
  if(wrap)next=(next%total+total)%total;else next=Math.max(0,Math.min(total-1,next));
  if(next==last[system])return false;last[system]=next;return true;}
 boolean alphabet(){return alphabet;}
 int cursor(){return cursor;}
 boolean enterAlphabet(int letter){if(!open||alphabet)return false;alphabet=true;cursor=Math.max(0,Math.min(25,letter));return true;}
 boolean moveAlphabet(int by){if(!alphabet)return false;int n=Math.max(0,Math.min(25,cursor+by));if(n==cursor)return false;cursor=n;return true;}
 boolean commit(int first){if(!alphabet)return false;alphabet=false;if(first>=0)last[system]=first;return true;}
 boolean back(){if(alphabet){commit(-1);return false;}open=false;return true;}
}
