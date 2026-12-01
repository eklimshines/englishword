"""PDF -> server/migrations/0002_seed_words.sql
usage: python scripts/extract.py IELTS_PTE_ADVANCED_VOCA_1000.pdf  (needs: pip install pymupdf)"""
import json, re, sys
import pymupdf

NUM_COLOR, LINK_COLOR = 16777215, 3820172  # 흰색 행 번호, 유의어 점프 번호


def parse_page(page):
    spans = [s for b in page.get_text("dict")["blocks"] for l in b.get("lines", []) for s in l["spans"] if s["text"].strip()]
    rows = {}  # 행 번호 span 의 y 를 행 중심으로 사용
    for s in spans:
        if s["color"] == NUM_COLOR and re.fullmatch(r"\d{3,4}", s["text"].strip()) and s["bbox"][1] > 95:
            rows[int(s["text"])] = {"y": (s["bbox"][1] + s["bbox"][3]) / 2, "spans": []}
    if not rows:
        return []
    for s in spans:
        y = (s["bbox"][1] + s["bbox"][3]) / 2
        if y < 95 or not 80 < s["bbox"][0] < 560:  # 행 번호·A–Z 탭 제외
            continue
        nid = min(rows, key=lambda k: abs(rows[k]["y"] - y))
        if abs(rows[nid]["y"] - y) < 25:
            rows[nid]["spans"].append(s)
    out = []
    for nid, r in sorted(rows.items()):
        ss = sorted(r["spans"], key=lambda s: (round(s["bbox"][1]), s["bbox"][0]))
        x = lambda s: s["bbox"][0]
        word = " ".join(s["text"].strip() for s in ss if x(s) < 186 and s["size"] > 9)
        pos = " ".join(s["text"].strip() for s in ss if x(s) < 186 and s["size"] < 7)
        meaning = " ".join(s["text"].strip() for s in ss if 186 <= x(s) < 286)
        syns, back = [], False
        for s in (s for s in r["spans"] if 286 <= x(s) < 422):  # PDF 순서 유지
            t = s["text"].strip()
            if t.startswith("↩"):
                back = True  # 이후 번호는 역링크 -> 무시
            elif t.startswith("≈"):
                back = False
                syns.append({"word": t[1:].strip(), "ref": None})
            elif re.fullmatch(r"\d{3}", t) and s["color"] == LINK_COLOR and syns and not back:
                syns[-1]["ref"] = int(t)
        colls = []
        for s in (s for s in ss if x(s) >= 422):
            if x(s) >= 428 or not colls:
                colls.append(s["text"].strip())
            else:
                colls[-1] += " " + s["text"].strip()  # 줄바꿈된 콜로케이션
        out.append({"id": nid, "word": word, "pos": pos, "meaning": meaning, "synonyms": syns, "collocations": colls})
    return out


def q(v):
    return "'" + v.replace("'", "''") + "'"


if __name__ == "__main__":
    words = [w for p in pymupdf.open(sys.argv[1]) for w in parse_page(p)]
    assert [w["id"] for w in words] == list(range(1, 1001)), "expected ids 1..1000"
    assert all(w["word"] and w["meaning"] and w["collocations"] for w in words)
    vals = ",\n".join(
        f"({w['id']},{q(w['word'])},{q(w['pos'])},{q(w['meaning'])},{q(json.dumps(w['synonyms'], ensure_ascii=False))}::jsonb,"
        f"ARRAY[{','.join(q(c) for c in w['collocations'])}]::text[])"
        for w in words
    )
    with open("server/migrations/0002_seed_words.sql", "w") as f:
        f.write(f"INSERT INTO words (id, word, pos, meaning, synonyms, collocations) VALUES\n{vals};\n")
    print(len(words), "words")
