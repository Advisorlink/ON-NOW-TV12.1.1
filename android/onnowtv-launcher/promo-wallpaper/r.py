from PIL import Image, ImageDraw, ImageFont
A='/app/android/onnowtv-launcher/app/src/main/'
S=2  # supersample
W,H=1728,360
def F(p,s): return ImageFont.truetype(p,int(s*S))
ital='/usr/share/fonts/truetype/liberation/LiberationSans-BoldItalic.ttf'
bold=A+'res/font/roboto_bold.ttf'; reg=A+'res/font/roboto_regular.ttf'
b=Image.new('RGBA',(W*S,H*S),(8,10,36,255))
im=Image.open(A+'assets/promo/default.jpg').convert('RGBA'); s=max(W*S/im.width,H*S/im.height)
im=im.resize((round(im.width*s),round(im.height*s)),Image.LANCZOS); b.paste(im,((W*S-im.width)//2,(H*S-im.height)//2))
g=Image.new('RGBA',(W*S,1)); px=g.load(); end=W*0.6*S
for x in range(W*S):
    t=min(x/end,1)
    a=(0xF2+(0xB3-0xF2)*(t/0.6)) if t<0.6 else 0xB3*(1-(t-0.6)/0.4)
    px[x,0]=(6,8,34,int(a))
b.alpha_composite(g.resize((W*S,H*S)))
d=ImageDraw.Draw(b)
def wrap(t,f,mx,n):
    out=[];line=''
    for w in t.split():
        c=(line+' '+w).strip()
        if d.textlength(c,font=f)>mx*S and line: out.append(line); line=w
        else: line=c
    if line: out.append(line)
    return out[:n]
title='Christmas Deal'; sub='Last orders before Christmas. Hurry to get yours in time. Special Christmas offer available.'
fh=F(ital,68); fs=F(reg,32)
heads=wrap(title,fh,W*0.46,2); subs=wrap(sub,fs,W*0.42,4)
y=180-(len(heads)*78+len(subs)*44+12)/2+39
for l in heads: d.text((56*S,y*S),l,font=fh,fill='white',anchor='lm'); y+=78
y+=-39+12+22
for l in subs: d.text((58*S,y*S),l,font=fs,fill=(0xD8,0xE2,0xFF),anchor='lm'); y+=44
ov=Image.new('RGBA',b.size,(0,0,0,0)); do=ImageDraw.Draw(ov); l=W-262
do.rounded_rectangle((l*S,44*S,(W-22)*S,316*S),20*S,fill=(6,8,34,0xD9)); b.alpha_composite(ov); d=ImageDraw.Draw(b); cx=l+120
d.rounded_rectangle(((cx-88)*S,56*S,(cx+88)*S,232*S),10*S,fill='white')
q=Image.open(A+'assets/promo/qr.png').convert('RGBA').resize((166*S,166*S),Image.NEAREST); b.paste(q,((cx-83)*S,61*S))
d.text((cx*S,256*S),'SCAN TO ORDER',font=F(bold,23),fill='white',anchor='mm'); d.text((cx*S,290*S),'0401 082 755',font=F(bold,29),fill=(0x6F,0xE0,0xFF),anchor='mm')
m=Image.new('L',b.size,0); ImageDraw.Draw(m).rounded_rectangle((0,0,W*S-1,H*S-1),28*S,fill=255)
ImageDraw.Draw(b).rounded_rectangle((1.5*S,1.5*S,(W-1.5)*S,(H-1.5)*S),28*S,outline=(0x6F,0xE0,0xFF,0xB3),width=3*S)
b=b.resize((W,H),Image.LANCZOS); m=m.resize((W,H),Image.LANCZOS)
bg=Image.open(A+'assets/bg/b30.jpg').convert('RGB').resize((1920,1080),Image.LANCZOS)
bg.paste(b.convert('RGB'),(96,196),m)
bg.save('christmas-home.jpg',quality=92); print(bg.size)
