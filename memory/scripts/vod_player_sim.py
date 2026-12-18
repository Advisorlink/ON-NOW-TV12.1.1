"""Plays a provider movie the way the box does (fill 90 s ahead, stop reading, refill under 50 s) and logs every
connection loss, how it was got back, and whether the picture would have frozen. Usage: vod_player_sim.py <minutes> [index]"""
import os, sys, re, time, socket, requests

for l in open('/app/backend/.env'):
    if l.startswith('REBORN_TEST_'):
        k, v = l.strip().split('=', 1); os.environ.setdefault(k, v.strip('"'))
U, P = os.environ['REBORN_TEST_USERNAME'], os.environ['REBORN_TEST_PASSWORD']
src = open('/app/android/onnow-one/app/src/main/java/tv/rebornplay/Gorilla.kt').read()
B = 'https://gorillaposition.xyz:' + re.search(r'const val PORT = "?(\d+)', src).group(1)
UA = {'User-Agent': 'Vesper-ExoPlayer/2.7.43'}
MIN = float(sys.argv[1]) if len(sys.argv) > 1 else 5
IDX = int(sys.argv[2]) if len(sys.argv) > 2 else 40
T0 = time.time()
def log(*a): print('%6.1f' % (time.time() - T0), *a, flush=True)

vods = requests.get(f'{B}/player_api.php', params={'username': U, 'password': P, 'action': 'get_vod_streams'}, headers=UA, timeout=60).json()
v = vods[IDX]
info = requests.get(f'{B}/player_api.php', params={'username': U, 'password': P, 'action': 'get_vod_info', 'vod_id': v['stream_id']}, headers=UA, timeout=60).json()
secs = int((info.get('info') or {}).get('duration_secs') or 0) or 6000
src_url = f"{B}/movie/{U}/{P}/{v['stream_id']}.{v.get('container_extension', 'mkv')}"

def resolve():
    r = requests.get(src_url, headers=UA, allow_redirects=False, timeout=20)
    return requests.compat.urljoin(src_url, r.headers['Location']) if r.status_code in range(301, 309) else None

def open_at(link, pos):
    r = requests.get(link, headers={**UA, 'Range': f'bytes={pos}-'}, stream=True, timeout=(20, 25))
    if r.status_code >= 400: r.close(); raise requests.HTTPError(str(r.status_code))
    return r

link = resolve(); r = open_at(link, 0)
size = int(r.headers.get('Content-Range', '/0').split('/')[-1] or 0)
bps = size / secs                      # bytes of file per second of film
log(f'movie idx {IDX}: {size >> 20} MB, {secs} s, {bps * 8 / 1e6:.1f} Mbps')
got = 0; started = time.time(); drops = fresh = freezes = 0; freeze_s = 0.0; loading = True; frozen_at = None
it = r.iter_content(65536)
while time.time() - T0 < MIN * 60 and got < size:
    played = (time.time() - started - freeze_s) * bps
    ahead = (got - played) / bps
    if ahead <= 0 and frozen_at is None and got > 0: frozen_at = time.time(); freezes += 1; log('PICTURE FROZE')
    if frozen_at is not None and ahead >= 5: freeze_s += time.time() - frozen_at; log(f'picture back after {time.time() - frozen_at:.1f}s'); frozen_at = None
    if loading and ahead >= 90: loading = False
    if not loading and ahead < 50: loading = True
    if not loading: time.sleep(0.5); continue
    try:
        got += len(next(it))
    except StopIteration:
        if got < size: drops += 1; log(f'server ended the connection at {got >> 20} MB ({ahead:.0f}s in hand)')
        else: break
    except (requests.RequestException, socket.error, OSError) as e:
        drops += 1; log(f'connection lost at {got >> 20} MB ({ahead:.0f}s in hand): {type(e).__name__}')
    else:
        continue
    for go in range(6):
        try:
            t = time.time(); r = open_at(link, got); it = r.iter_content(65536); log(f'  reopened in {time.time() - t:.1f}s'); break
        except requests.HTTPError as e:
            log(f'  link answered {e}; asking for a fresh one'); link = resolve(); fresh += 1
        except Exception as e:
            log(f'  reopen failed: {type(e).__name__}'); time.sleep(1)
    else:
        log('  GAVE UP'); break
log(f'DONE watched {time.time() - started:.0f}s: connection losses {drops}, fresh links {fresh}, picture freezes {freezes} ({freeze_s:.0f}s)')
