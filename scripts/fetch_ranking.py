"""
千部级全平台影视动漫热榜深度采集器（默认单次抓取 1,500～3,000+ 部）
支持三大高容量数据源自动合并去重，输出 data/ranking.json：
1. B站 PGC 全分类索引 API（免 Key）：番剧 / 国创 / 电影 / 电视剧，每类翻页拉取（默认每类 10 页 × 20 = 800 部）
2. 豆瓣公开全题材热榜（免 Key）：覆盖电影/国产剧/美剧/日剧/韩剧/动漫等 16 个高频分类，深度翻页拉取（默认 800～1,200+ 部）
3. TMDB 官方 API（可选，配置环境变量 TMDB_API_KEY）：热门/高分/最新电影与剧集/动漫深度翻页（默认每类 15 页，再叠加 1,200+ 部高清海报+中文简介）

可通过环境变量调节规模：
- BILI_PAGES=10   （每频道翻页数，每页20部）
- DOUBAN_PAGES=5  （每题材翻页数，每页20部）
- TMDB_PAGES=15   （每接口翻页数，每页20部）
"""
import json
import os
import time
import urllib.parse
import urllib.request
from datetime import datetime, timezone

HEADERS = {
    "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36",
    "Accept": "application/json, text/plain, */*",
    "Referer": "https://movie.douban.com/"
}

TMDB_API_KEY = os.environ.get("TMDB_API_KEY", "").strip()
BILI_PAGES = int(os.environ.get("BILI_PAGES", "10"))
DOUBAN_PAGES = int(os.environ.get("DOUBAN_PAGES", "5"))
TMDB_PAGES = int(os.environ.get("TMDB_PAGES", "15"))
TMDB_IMG = "https://image.tmdb.org/t/p/w500"

def fetch_json(url: str, extra_headers=None, timeout=15):
    hdrs = dict(HEADERS)
    if extra_headers:
        hdrs.update(extra_headers)
    req = urllib.request.Request(url, headers=hdrs)
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8", errors="ignore"))

def fetch_bilibili_index():
    """B站官方公开索引接口（免 Key）：season_type 1=番剧, 4=国创, 2=电影, 5=电视剧"""
    results = []
    channels = [
        (4, "动漫", "B站国创", ["哔哩哔哩"]),
        (1, "动漫", "B站番剧", ["哔哩哔哩"]),
        (2, "电影", "B站电影", ["哔哩哔哩", "腾讯视频"]),
        (5, "电视剧", "B站电视剧", ["哔哩哔哩", "爱奇艺"]),
    ]
    for stype, cat, label, platforms in channels:
        for page in range(1, BILI_PAGES + 1):
            try:
                url = (
                    f"https://api.bilibili.com/pgc/season/index/result?"
                    f"st={stype}&order=2&season_version=-1&spoken_language_type=-1&area=-1&is_finish=-1"
                    f"&copyright=-1&season_status=-1&season_month=-1&year=-1&style_id=-1&sort=0"
                    f"&page={page}&season_type={stype}&pagesize=20&type=1"
                )
                data = fetch_json(url, {"Referer": "https://www.bilibili.com/"})
                rows = data.get("data", {}).get("list", [])
                if not rows:
                    break
                for idx, row in enumerate(rows):
                    title = (row.get("title") or "").strip()
                    if not title:
                        continue
                    score_raw = row.get("score", "")
                    try:
                        rating = round(float(score_raw), 1) if score_raw else None
                    except Exception:
                        rating = None
                    rank_pos = (page - 1) * 20 + idx
                    heat = max(60, 98 - rank_pos // 6)
                    order_txt = row.get("order", "")
                    pub = row.get("index_show", "热播中")
                    results.append({
                        "id": f"bili-idx-{row.get('season_id', f'{stype}-{rank_pos}')}",
                        "title": title,
                        "category": cat,
                        "platforms": platforms,
                        "releaseDate": datetime.now(timezone.utc).strftime("%Y-%m-%d"),
                        "heatScore": heat,
                        "heatDetail": f"{label}热度榜第{rank_pos+1}位 · {order_txt} · {pub}",
                        "rating": rating,
                        "badgeText": f"{label} #{rank_pos+1}",
                        "cast": label,
                        "meta": f"{cat} · {pub}",
                        "poster": row.get("cover", ""),
                        "synopsis": row.get("subTitle") or f"{label}热门作品（{pub}），{order_txt}。"
                    })
                time.sleep(0.25)
            except Exception as e:
                print(f"[WARN] B站索引 {label} page={page} 跳过: {e}")
                break
    return results

def fetch_douban_deep():
    """豆瓣多题材深度翻页（免 Key）"""
    results = []
    queries = [
        ("movie", "热门", "电影", ["腾讯视频", "爱奇艺", "优酷"]),
        ("movie", "最新", "电影", ["爱奇艺", "腾讯视频", "优酷"]),
        ("movie", "豆瓣高分", "电影", ["腾讯视频", "优酷"]),
        ("movie", "华语", "电影", ["腾讯视频", "爱奇艺", "优酷", "芒果TV"]),
        ("movie", "动作", "电影", ["腾讯视频", "优酷"]),
        ("movie", "科幻", "电影", ["爱奇艺", "腾讯视频"]),
        ("movie", "喜剧", "电影", ["腾讯视频", "爱奇艺"]),
        ("movie", "悬疑", "电影", ["爱奇艺", "优酷"]),
        ("tv", "国产剧", "电视剧", ["腾讯视频", "爱奇艺", "优酷", "芒果TV"]),
        ("tv", "热门", "电视剧", ["腾讯视频", "爱奇艺", "优酷"]),
        ("tv", "美剧", "电视剧", ["腾讯视频", "爱奇艺"]),
        ("tv", "日剧", "电视剧", ["哔哩哔哩", "优酷"]),
        ("tv", "韩剧", "电视剧", ["爱奇艺", "优酷"]),
        ("tv", "港剧", "电视剧", ["优酷", "腾讯视频"]),
        ("tv", "日本动画", "动漫", ["哔哩哔哩", "腾讯视频"]),
        ("tv", "国产动画", "动漫", ["腾讯视频", "哔哩哔哩", "优酷", "爱奇艺"]),
    ]
    for mtype, tag, category, default_platforms in queries:
        for p in range(DOUBAN_PAGES):
            page_start = p * 20
            try:
                q_tag = urllib.parse.quote(tag)
                url = f"https://movie.douban.com/j/search_subjects?type={mtype}&tag={q_tag}&sort=recommend&page_limit=20&page_start={page_start}"
                data = fetch_json(url)
                subjects = data.get("subjects", [])
                if not subjects:
                    break
                for idx, row in enumerate(subjects):
                    title = (row.get("title") or "").strip()
                    if not title:
                        continue
                    try:
                        rating = round(float(row.get("rate", 0)), 1)
                    except Exception:
                        rating = None
                    rank_pos = page_start + idx
                    heat = max(62, 96 - rank_pos // 4)
                    results.append({
                        "id": f"db-{row.get('id', f'{tag}-{rank_pos}')}",
                        "title": title,
                        "category": category,
                        "platforms": default_platforms[:2],
                        "releaseDate": datetime.now(timezone.utc).strftime("%Y-%m-%d"),
                        "heatScore": heat,
                        "heatDetail": f"豆瓣「{tag}」榜第{rank_pos+1}位",
                        "rating": rating if rating and rating > 0 else None,
                        "badgeText": f"豆瓣 {rating} 分" if rating else f"豆瓣{tag}",
                        "cast": f"豆瓣{tag}",
                        "meta": f"{category} · {tag}",
                        "poster": row.get("cover", ""),
                        "synopsis": f"入选豆瓣「{tag}」榜单第{rank_pos+1}名热门{category}，当前评分 {rating or '待定'}。"
                    })
                time.sleep(0.35)
            except Exception as e:
                print(f"[WARN] 豆瓣 {tag} offset={page_start} 跳过: {e}")
                break
    return results

def fetch_tmdb_deep():
    """TMDB 深度翻页（需配置 TMDB_API_KEY，带精确上线日期 + 高清海报 + 完整中文简介）"""
    if not TMDB_API_KEY:
        return []
    results = []
    endpoints = [
        ("电影", "https://api.themoviedb.org/3/trending/movie/week"),
        ("电影", "https://api.themoviedb.org/3/movie/popular"),
        ("电影", "https://api.themoviedb.org/3/movie/top_rated"),
        ("电视剧", "https://api.themoviedb.org/3/trending/tv/week"),
        ("电视剧", "https://api.themoviedb.org/3/tv/popular"),
        ("电视剧", "https://api.themoviedb.org/3/tv/top_rated"),
    ]
    for base_cat, base_url in endpoints:
        for page in range(1, TMDB_PAGES + 1):
            try:
                url = f"{base_url}?api_key={TMDB_API_KEY}&language=zh-CN&page={page}"
                data = fetch_json(url)
                rows = data.get("results", [])
                if not rows:
                    break
                for row in rows:
                    poster_path = row.get("poster_path")
                    if not poster_path:
                        continue
                    is_anime = 16 in row.get("genre_ids", [])
                    cat = "动漫" if is_anime else base_cat
                    title = (row.get("title") or row.get("name") or "").strip()
                    if not title:
                        continue
                    release = row.get("release_date") or row.get("first_air_date") or "2026-01-01"
                    rating = round(float(row.get("vote_average", 0.0)), 1)
                    pop = min(99, max(60, int(60 + min(row.get("popularity", 30) / 10.0, 39))))
                    platforms = ["腾讯视频", "爱奇艺", "优酷"] if cat == "电影" else (["哔哩哔哩", "腾讯视频"] if cat == "动漫" else ["腾讯视频", "爱奇艺", "芒果TV"])
                    results.append({
                        "id": f"tmdb-{cat}-{row['id']}",
                        "title": title,
                        "category": cat,
                        "platforms": platforms,
                        "releaseDate": release,
                        "heatScore": pop,
                        "heatDetail": f"全网热度指数 {pop} · 上线 {release}",
                        "rating": rating if rating > 0 else None,
                        "badgeText": f"评分 {rating}" if rating > 0 else "热门上新",
                        "cast": "TMDB 全网片库",
                        "meta": f"{cat} · 上线 {release}",
                        "poster": f"{TMDB_IMG}{poster_path}",
                        "synopsis": row.get("overview") or "暂无详细剧情简介。"
                    })
            except Exception as e:
                print(f"[WARN] TMDB {base_url} page={page} 跳过: {e}")
                break
    return results

PROXY_IMG_BASE = "https://vidda-tv-ranking.pages.dev/img?u="

def _shrink_hdslb(url: str) -> str:
    # B站图床支持 @800w.webp 缩略后缀，把 1MB+ 原图压到几十~一百多 KB；已带缩放后缀则原样返回。
    if "hdslb.com" not in url or "@" in url:
        return url
    return url + "@800w.webp"

def wrap_poster(poster: str) -> str:
    # 豆瓣 / B站海报走 Pages 防盗链代理；已是代理地址则保持幂等；TMDB 等其余图床直连。
    if not poster or not poster.startswith("http"):
        return poster
    if poster.startswith(PROXY_IMG_BASE):
        return poster
    if "doubanio.com" in poster:
        return PROXY_IMG_BASE + urllib.parse.quote(poster, safe="")
    if "hdslb.com" in poster:
        return PROXY_IMG_BASE + urllib.parse.quote(_shrink_hdslb(poster), safe="")
    return poster

def merge_and_dedupe(all_items):
    seen = {}
    for item in all_items:
        key = (item["title"].strip().lower(), item["category"])
        if key not in seen:
            seen[key] = item
        else:
            ex = seen[key]
            if len(item.get("synopsis", "")) > len(ex.get("synopsis", "")):
                ex["synopsis"] = item["synopsis"]
            if item.get("heatScore", 0) > ex.get("heatScore", 0):
                ex["heatScore"] = item["heatScore"]
            if not ex.get("rating") and item.get("rating"):
                ex["rating"] = item["rating"]
            if item.get("releaseDate", "") and item["releaseDate"] != datetime.now(timezone.utc).strftime("%Y-%m-%d"):
                ex["releaseDate"] = item["releaseDate"]
            ex["platforms"] = list(dict.fromkeys(ex["platforms"] + item["platforms"]))
    return sorted(seen.values(), key=lambda x: (x.get("heatScore", 0), x.get("releaseDate", "")), reverse=True)

def load_existing():
    """读取现有片单作为兜底池：某一路源本次被封/超时，旧条目不被残缺新数据覆盖。"""
    path = os.path.join("data", "ranking.json")
    if not os.path.exists(path):
        return []
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f).get("items", [])
    except Exception as e:
        print(f"[WARN] 读取旧片单失败: {e}")
        return []

def main():
    collected = []
    collected.extend(fetch_bilibili_index())
    collected.extend(fetch_douban_deep())
    collected.extend(fetch_tmdb_deep())

    existing = load_existing()
    # 新数据在前、旧兜底在后；同标题+分类时新条目优先，旧条目补缺。
    merged = merge_and_dedupe(collected + existing)
    if not merged:
        print("本次未拉取到新数据，保留现有文件。")
        return
    print(f"本次新抓 {len(collected)} 部，合并旧片单 {len(existing)} 部，去重后 {len(merged)} 部")

    for item in merged:
        item["poster"] = wrap_poster(item.get("poster", ""))

    os.makedirs("data", exist_ok=True)
    payload = {
        "updatedAt": datetime.now(timezone.utc).isoformat(),
        "total": len(merged),
        "items": merged
    }
    # Compact JSON for fast TV loading even with 2,000+ items
    out_path = os.path.join("data", "ranking.json")
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, separators=(",", ":"))
    print(f"成功采集并去重 {len(merged)} 部影视动漫 -> {out_path} ({os.path.getsize(out_path)//1024} KB)")

if __name__ == "__main__":
    main()
