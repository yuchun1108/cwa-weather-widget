"""把 taiwan-atlas 的 towns-10t.json (TopoJSON) 轉成 App 用的 towns.txt。

用法: python3 tools/build_towns.py towns-10t.json app/src/main/assets/towns.txt

每行: 縣市|鄉鎮|氣象署網站的鄉鎮代碼|環;環;...   環: x0,y0,dx,dy,...  (單位 1e-4 度, 第一點絕對值, 其後為差值)
"""
import json
import sys

SCALE = 10000


def town_id(code):
    """內政部 8 碼 -> 氣象署網站 7 碼。直轄市 63000020 -> 6300200，其他 10002010 -> 1000201。"""
    return code[:2] + "0" + code[5:7] + "00" if code.startswith("6") else code[:7]


def main(src, dst):
    topo = json.load(open(src, encoding="utf-8"))
    sx, sy = topo["transform"]["scale"]
    tx, ty = topo["transform"]["translate"]
    arcs = []
    for arc in topo["arcs"]:
        x = y = 0
        pts = []
        for dx, dy in arc:
            x += dx
            y += dy
            pts.append((x * sx + tx, y * sy + ty))
        arcs.append(pts)

    def ring(refs):
        pts = []
        for r in refs:
            a = arcs[r] if r >= 0 else arcs[~r][::-1]
            pts.extend(a if not pts else a[1:])
        q = []
        for lon, lat in pts:
            p = (round(lon * SCALE), round(lat * SCALE))
            if not q or q[-1] != p:
                q.append(p)
        return q

    lines = []
    for g in topo["objects"]["towns"]["geometries"]:
        polys = g["arcs"] if g["type"] == "MultiPolygon" else [g["arcs"]]
        rings = [ring(r) for poly in polys for r in poly]
        out = []
        for r in rings:
            if len(r) < 4:
                continue
            px, py = r[0]
            vals = [px, py]
            for x, y in r[1:]:
                vals += [x - px, y - py]
                px, py = x, y
            out.append(",".join(map(str, vals)))
        p = g["properties"]
        fix = lambda s: s.replace("台", "臺")
        lines.append(f"{fix(p['COUNTYNAME'])}|{fix(p['TOWNNAME'])}|{town_id(p['TOWNCODE'])}|{';'.join(out)}")
    lines.sort()
    open(dst, "w", encoding="utf-8").write("\n".join(lines) + "\n")
    print(len(lines), "towns")


main(*sys.argv[1:])
