import sys, math, requests, json
B = "https://onnowhub.com/launcher/api/admin/uploads/chunk"
F = sys.argv[2]
CH = 4 * 1024 * 1024
data = open(F, "rb").read()
n = math.ceil(len(data) / CH)

def up(payload):
    r = requests.post(f"{B}/init", data={"filename": F.split("/")[-1], "total": n}, timeout=60); r.raise_for_status()
    uid = r.json()["upload_id"]
    for i in range(n):
        r = requests.post(f"{B}/append/{uid}/{i}", data=data[i*CH:(i+1)*CH], headers={"Content-Type": "application/octet-stream"}, timeout=120); r.raise_for_status()
    r = requests.post(f"{B}/finalize/{uid}", json=payload, timeout=300)
    print(r.status_code, json.dumps(r.json())[:400])

if sys.argv[1] == "tile":
    up({"kind": "dock-apk", "key": "live-tv2"})
else:
    up({"kind": "apk", "name": "ON NOW V2 Live TV"})
