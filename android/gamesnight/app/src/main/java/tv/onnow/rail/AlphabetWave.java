package tv.onnow.rail;
final class AlphabetWave {
 static final int MS=82;
 static float clamp(float x){return Math.max(0,Math.min(1,x));}
 static float ease(float progress){float a=1-clamp(progress);return 1-a*a*a;}
 static float lerp(float a,float b,float f){return a+(b-a)*f;}
 static float heat(float distance){float a=clamp(1-Math.abs(distance)/2.25f);return a*a*(3-2*a);}
 static float pulse(float elapsed){float t=clamp(elapsed);return 4*t*(1-t);}
 static float focusHeat(float distance,float pulse){float main=clamp(1-Math.abs(distance));return Math.max(main,pulse*.54f*heat(distance));}
 static float size(float distance,float strength){return size(distance,strength,0);}
 static float size(float distance,float strength,float pulse){return 23+22*strength*focusHeat(distance,pulse);}
 static float center(float index,float cursor,float strength){float d=index-cursor;return 255+29*index+12*strength*d*(float)Math.exp(-Math.abs(d)*.81f);}
}
