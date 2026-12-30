// Cloudflare Pages 图片防盗链代理：只放行豆瓣 / B站 / TMDB 官方图床，
// 转发时带上对应站点 Referer，避免原图站校验 Referer 导致裂图。
// 电视端列宽只有 216 物理像素，B站图统一降到 320w（80KB -> 约 28KB），首屏出图快 2~3 倍。

const ALLOW = /^https?:\/\/(img\d*\.doubanio\.com|i\d*\.hdslb\.com|image\.tmdb\.org)\//;
const THUMB_WIDTH = 240;

function shrink(url) {
  // 豆瓣 s_ratio_poster 本身就是小图，不用处理
  if (!url.includes("hdslb.com")) return url;
  // B站图床参数形如 xxx.jpg@800w.webp / xxx.png@480w_1e_1c.webp
  if (/@\d+w/.test(url)) {
    return url.replace(/@\d+w([^@]*)$/, `@${THUMB_WIDTH}w$1`);
  }
  return `${url}@${THUMB_WIDTH}w.webp`;
}

export async function onRequest(context) {
  const raw = new URL(context.request.url).searchParams.get("u");
  if (!raw || !ALLOW.test(raw)) {
    return new Response("Forbidden", { status: 403 });
  }

  const target = shrink(raw);

  let referer = "";
  if (target.includes("doubanio.com")) {
    referer = "https://movie.douban.com/";
  } else if (target.includes("hdslb.com")) {
    referer = "https://www.bilibili.com/";
  }

  const resp = await fetch(target, {
    headers: {
      "Referer": referer,
      "User-Agent": "Mozilla/5.0",
      "Accept": "image/webp,image/apng,image/*,*/*;q=0.8"
    },
    cf: { cacheEverything: true, cacheTtl: 604800 }
  });

  return new Response(resp.body, {
    status: resp.status,
    headers: {
      "Content-Type": resp.headers.get("Content-Type") || "image/jpeg",
      "Cache-Control": "public, max-age=604800, immutable",
      "Access-Control-Allow-Origin": "*"
    }
  });
}
