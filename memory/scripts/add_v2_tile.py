"""Adds the ON NOW TV V2.1 Movies & TV Shows tile (no install file) as the last home tile. Usage: add_v2_tile.py <launcher base url>"""
import sys, json, requests
L = sys.argv[1].rstrip('/'); A = '/app/memory/assets/'
tiles = requests.get(L + '/api/admin/store', timeout=60).json()['dock_tiles']
if any(t.get('target_package') == 'tv.onnow.movies' for t in tiles): sys.exit('already there')
r = requests.post(L + '/api/admin/dock/add', timeout=60, json={
    'key': 'movies-v2', 'label': 'Movies & TV Shows', 'sub': 'The all new experience', 'target_package': 'tv.onnow.movies',
    'accent': '#3dd8ff', 'heading': 'Movies & TV Shows', 'subheading': 'THE ALL NEW EXPERIENCE',
    'description': 'ON NOW TV V2.1: the next generation of movies and TV shows.', 'cta_label': 'ENTER'})
print(r.status_code, r.text[:200]); r.raise_for_status(); k = r.json()['tile']['key']
for kind, f, ct in (('image', 'v2-movies-tile.png', 'image/png'), ('wallpaper', 'v2-movies-wallpaper.jpg', 'image/jpeg')):
    r = requests.post(f'{L}/api/admin/dock/{k}/{kind}', timeout=120, files={'file': (f, open(A + f, 'rb'), ct)}); print(kind, r.status_code, r.text[:120])
t = requests.get(L + '/api/admin/store', timeout=60).json()['dock_tiles']
print(len(t), json.dumps(t[-1])[:400])
