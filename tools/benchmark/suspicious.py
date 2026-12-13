"""의심 이미지 표시 (사람이 눈으로 볼 대상 줄이기)

- 너무 작음: 높이 < min_height 또는 너비 < min_width
- 너무 큼: 페이지 넓이 대비 max_area_ratio 이상 (페이지를 통째로 자른 경우)
- 같은 이미지: 서로 다른 caption인데 크기·내용 해시가 같음 (나란히 놓인 그림이 같은 영역으로 잘린 경우)
"""
import hashlib
from pathlib import Path

from PIL import Image

from common import canonical_name


def page_size_px(scfg: dict, page_size_pt: list[float] | None) -> tuple[float, float]:
    if page_size_pt:
        scale = scfg["dpi"] / 72
        return page_size_pt[0] * scale, page_size_pt[1] * scale
    return scfg["page_width"], scfg["page_height"]


def check_images(parse: dict, storage_dir: Path, scfg: dict,
                 page_size_pt: list[float] | None = None) -> tuple[list[dict], list[dict]]:
    """(이미지 정보 목록, 의심 목록) 반환"""
    page_w, page_h = page_size_px(scfg, page_size_pt)
    page_area = page_w * page_h
    infos = []
    for kind in ("tables", "figures"):
        for item in parse.get(kind) or []:
            rel = item.get("imagePath")
            info = {"kind": kind, "caption": canonical_name(item.get("caption")),
                    "index": item.get("index"), "imagePath": rel, "reasons": []}
            infos.append(info)
            if not rel:
                continue   # 이미지 없이 CSV만 있는 표
            path = storage_dir / rel
            if not path.exists():
                info["reasons"].append("이미지 파일 없음")
                continue
            try:
                with Image.open(path) as im:
                    w, h = im.size
                    digest = hashlib.md5(im.convert("RGB").tobytes()).hexdigest()
            except OSError:
                info["reasons"].append("이미지 열기 실패")
                continue
            info.update(size=[w, h], hash=digest)
            if h < scfg["min_height"] or w < scfg["min_width"]:
                info["reasons"].append(f"너무 작음 {w}×{h}px")
            ratio = w * h / page_area
            if ratio >= scfg["max_area_ratio"]:
                info["reasons"].append(f"페이지의 {ratio * 100:.0f}% 크기")

    # 같은 크기·같은 내용인데 caption이 다른 경우
    groups: dict[tuple, list[dict]] = {}
    for info in infos:
        if "hash" in info:
            groups.setdefault((*info["size"], info["hash"]), []).append(info)
    for group in groups.values():
        captions = {i["caption"] for i in group}
        if len(group) > 1 and (len(captions) > 1 or None in captions):
            for info in group:
                others = [i["caption"] or "(caption 없음)" for i in group if i is not info]
                info["reasons"].append("같은 이미지: " + ", ".join(others))

    flagged = [i for i in infos if i["reasons"]]
    return infos, flagged
