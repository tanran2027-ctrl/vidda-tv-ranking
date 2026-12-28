// Cloudflare Pages 图片防盗链代理：只放行豆瓣 / B站 / TMDB 官方图床，
// 转发时带上对应站点 Referer，避免原图站校验 Referer 导致裂图。
export async function onRequest(context) {
  const url = new URL(context.request.url).searchParams.get("u");
  if (!url || !/^https?:\/\/(img\d*\.doubanio\.com|i\d*\.hdslb\.com|image\.tmdb\.org)\//.test(url)) {
    return new Response("Forbidden", { status: 403 });
  }

  let referer = "";
  if (url.includes("doubanio.com")) {
    referer = "https://movie.douban.com/";
  } else if (url.includes("hdslb.com")) {
    referer = "https://www.bilibili.com/";
  }

  const resp = await fetch(url, {
    headers: { "Referer": referer, "User-Agent": "Mozilla/5.0" }
  });

  return new Response(resp.body, {
    status: resp.status,
    headers: {
      "Content-Type": resp.headers.get("Content-Type") || "image/jpeg",
      "Cache-Control": "public, max-age=86400"
    }
  });
}
