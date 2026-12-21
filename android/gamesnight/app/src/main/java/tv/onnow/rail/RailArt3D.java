package tv.onnow.rail;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import java.io.*;
import java.nio.*;
import java.util.Scanner;
import java.util.Locale;

/** Separate real-depth mesh passes. The same corner projection carries the logo UV and tile face. */
final class RailArt3D {
    final AssetManager assets;
    final float[][] corners=new float[5][8], shown=new float[7][8];
    final int[] mark=new int[RailState.COUNT], markW=new int[RailState.COUNT],markH=new int[RailState.COUNT], markId=new int[7];
    final float[] hot=new float[7], bx=new float[7], by=new float[7];
    int cp,cm,cpPoint,cpMeta,cpFocus,cpChrome,tp,tpPoint,tpMeta,tpTop,tpBottom,tpLogo,tpBox,tpHot,tpPass;
    Mesh rail,shadow,tile,aura;
    RailArt3D(AssetManager am){assets=am;}
    String source(String n) throws IOException{
        try(InputStream i=assets.open("arcade/"+n);ByteArrayOutputStream o=new ByteArrayOutputStream()){
            byte[] b=new byte[2048]; int k;
            while((k=i.read(b))!=-1)o.write(b,0,k);
            return o.toString("UTF-8");
        }
    }
    void init(){
        try{
            cp=ArcadeMenu.program(source("chrome.vert"),source("chrome.frag"));
            tp=ArcadeMenu.program(source("tile.vert"),source("tile.frag"));
            cpPoint=attr(cp,"point");cpMeta=attr(cp,"meta");cpFocus=uni(cp,"focusX");cpChrome=uni(cp,"chromeMap");
            tpPoint=attr(tp,"point");tpMeta=attr(tp,"meta");tpTop=uni(tp,"topCorners");tpBottom=uni(tp,"bottomCorners");
            tpLogo=uni(tp,"emblem");tpBox=uni(tp,"logoBox");tpHot=uni(tp,"focus");tpPass=uni(tp,"passKind");
            rail=new Mesh("chrome-rail.mesh");shadow=new Mesh("tile-shadow.mesh");
            tile=new Mesh("curved-tile.mesh");aura=new Mesh("tile-aura.mesh");
            try(Scanner sc=new Scanner(assets.open("arcade/rail-layout.txt"),"UTF-8").useLocale(Locale.US)){
                for(float[] c:corners)for(int n=0;n<c.length;n++)c[n]=sc.nextFloat();
            }
            GLES20.glGenTextures(mark.length,mark,0);
            int[] chrome=new int[1];GLES20.glGenTextures(1,chrome,0);cm=chrome[0];
            loadTexture("chrome-map.jpg",cm,-1);
            for(int i=0;i<mark.length;i++)loadTexture("mark-"+i+".png",mark[i],i);
        }catch(IOException e){throw new IllegalStateException("Rail artwork not available",e);}
    }
    void loadTexture(String name,int target,int index) throws IOException {
       try(InputStream is=assets.open("arcade/"+name)){
           Bitmap b=BitmapFactory.decodeStream(is);
           if(b==null)throw new IOException(name);
           if(index>=0){markW[index]=b.getWidth();markH[index]=b.getHeight();}
           GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,target);
           GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
           GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
           GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
           GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
           GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,b,0);b.recycle();
       }
    }
    void layout(float phase) {
        final int mid=Math.round(phase);
        for(int j=0;j<7;j++){
            int k=mid+j-3;
            float r=k-phase;
            int i=Math.min(3,Math.max(0,(int)Math.floor(r+2)));
            float f=r+2-i;
            float[] a=corners[i],b=corners[i+1],d=shown[j];
            for(int n=0;n<8;n++)d[n]=a[n]+(b[n]-a[n])*f;
            markId[j]=RailState.index(k);
            hot[j]=Math.max(0f,1f-Math.abs(r)*1.27f);
            float w=(d[2]+d[6]-d[0]-d[4])*.5f;
            float h=(d[5]+d[7]-d[1]-d[3])*.5f;
            float ratio=markW[markId[j]]/(float)markH[markId[j]];
            float maxW=(.74f+.105f*hot[j])*w, maxH=(.58f+.008f*hot[j])*h;
            float inkW=Math.min(maxW,maxH*ratio);
            bx[j]=inkW/w;by[j]=inkW/ratio/h;
        }
    }
    void draw(float phase){
        layout(phase);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
        GLES20.glDisable(GLES20.GL_BLEND);
        // Tiles are drawn first: hidden rail fragments can early-out on compatible hardware.
        GLES20.glUseProgram(tp);GLES20.glUniform1i(tpLogo,0);GLES20.glUniform1f(tpPass,1f);
        tile.bind(tpPoint,tpMeta);
        for(int j=0;j<7;j++){
            if(outside(j))continue;
            inputs(j);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,mark[markId[j]]);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,tile.count);
        }
        tile.disable(tpPoint,tpMeta);
        GLES20.glUseProgram(cp);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,cm);GLES20.glUniform1i(cpChrome,0);
        GLES20.glUniform1f(cpFocus,960);
        rail.bind(cpPoint,cpMeta);GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,rail.count);rail.disable(cpPoint,cpMeta);
        GLES20.glDepthMask(false);
        GLES20.glEnable(GLES20.GL_BLEND);GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA,GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(tp);GLES20.glUniform1f(tpPass,0f);
        shadow.bind(tpPoint,tpMeta);
        for(int j=0;j<7;j++){if(outside(j))continue;inputs(j);GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,shadow.count);}
        shadow.disable(tpPoint,tpMeta);
        GLES20.glUniform1f(tpPass,2f);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA,GLES20.GL_ONE);
        aura.bind(tpPoint,tpMeta);
        for(int j=1;j<=5;j++){if(hot[j]>.01f){inputs(j);GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,aura.count);}}
        aura.disable(tpPoint,tpMeta);
        GLES20.glDepthMask(true);GLES20.glDisable(GLES20.GL_BLEND);GLES20.glDisable(GLES20.GL_DEPTH_TEST);
    }
    boolean outside(int j){float[] d=shown[j];return d[2]<-14 || d[0]>1934;}
    void inputs(int j){
        float[] d=shown[j];
        GLES20.glUniform4fv(tpTop,1,d,0);GLES20.glUniform4fv(tpBottom,1,d,4);
        GLES20.glUniform1f(tpHot,hot[j]);GLES20.glUniform2f(tpBox,bx[j],by[j]);
    }
    static int attr(int p,String n){return GLES20.glGetAttribLocation(p,n);}
    static int uni(int p,String n){return GLES20.glGetUniformLocation(p,n);}
    final class Mesh {
        final FloatBuffer data;final int count;
        Mesh(String file)throws IOException{
            try(DataInputStream f=new DataInputStream(new BufferedInputStream(assets.open("arcade/"+file)))){
                count=f.readInt();float[] a=new float[count*5];
                for(int i=0;i<a.length;i++)a[i]=f.readFloat();
                data=ArcadeMenu.buf(a);
            }
        }
        void bind(int pos,int uv){
            data.position(0);GLES20.glVertexAttribPointer(pos,3,GLES20.GL_FLOAT,false,20,data);
            data.position(3);GLES20.glVertexAttribPointer(uv,2,GLES20.GL_FLOAT,false,20,data);
            GLES20.glEnableVertexAttribArray(pos);GLES20.glEnableVertexAttribArray(uv);
        }
        void disable(int pos,int uv){GLES20.glDisableVertexAttribArray(pos);GLES20.glDisableVertexAttribArray(uv);}
    }
}
