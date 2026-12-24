#!/bin/bash
# Builds the Live TV web app (iPhone / iPad) from the same page the Android phone app shows.
set -e
SRC=/app/android/onnowtv-livetv/app/src/main/assets/phone
OUT=/app/frontend/public
mkdir -p $OUT/otg-live
cp $SRC/*.ttf $SRC/otg.png $SRC/logos.js $OUT/otg-live/
rm -rf $OUT/otg-live/sp && cp -r $SRC/sp $OUT/otg-live/sp
V=$(date +%s)
python3 - "$SRC/index.html" "$OUT/otg-live.html" "$V" <<'E'
import sys
s = open(sys.argv[1]).read(); v = sys.argv[3]
s = s.replace('src:url(geist', 'src:url(otg-live/geist').replace('src="otg.png"', 'src="otg-live/otg.png?v=%s"' % v).replace("const SP='sp/'", "const SP='otg-live/sp/'").replace('src="logos.js"', 'src="otg-live/logos.js?v=%s"' % v)
head = ('<title>On The Go Live TV</title>\n<meta name="theme-color" content="#060914">\n<meta name="apple-mobile-web-app-capable" content="yes">\n<meta name="mobile-web-app-capable" content="yes">\n'
        '<meta name="apple-mobile-web-app-status-bar-style" content="black-translucent">\n<meta name="apple-mobile-web-app-title" content="LIVE TV">\n<meta name="robots" content="noindex">\n'
        '<link rel="manifest" href="otg-live/manifest.json">\n<link rel="apple-touch-icon" href="hub-assets/otg-live-icon-180.png">')
assert '<title>ON NOW Live TV</title>' in s; s = s.replace('<title>ON NOW Live TV</title>', head)
mock = """<script>if(!window.Box)document.write('<script src="mock.js"><\\/script>')</script>"""
assert mock in s; s = s.replace(mock, '<script src="hub-assets/a2hs.js?v=%s"></script>\n<script src="otg-live/box.js?v=%s"></script>\n<script src="otg-live/more.js?v=%s"></script>' % (v, v, v))
assert "Live TV '+esc(b.version)+'  /  Phone" in s; s = s.replace("Live TV '+esc(b.version)+'  /  Phone", "Live TV '+esc(b.version)+'")
end = '</script>\n</body></html>'
assert end in s; s = s.replace(end, '</script>\n<script src="otg-live/tv.js?v=%s"></script>\n<script src="hub-assets/trial.js?v=3"></script>\n</body></html>' % v)
open(sys.argv[2], 'w').write(s)
E
echo "otg-live.html built"
