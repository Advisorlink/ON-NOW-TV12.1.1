import os,sys,json,time,re,requests
for l in open('/app/backend/.env'):
    if l.startswith('REBORN_TEST_'): k,v=l.strip().split('=',1); os.environ.setdefault(k,v.strip('"'))
U=os.environ.get('REBORN_TEST_USERNAME'); P=os.environ.get('REBORN_TEST_PASSWORD')
src=open('/app/android/onnow-one/app/src/main/java/tv/rebornplay/Gorilla.kt').read()
port=re.search(r'const val PORT = "?(\d+)',src).group(1); B=f'https://gorillaposition.xyz:{port}'
