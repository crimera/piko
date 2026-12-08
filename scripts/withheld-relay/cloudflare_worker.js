// Cloudflare Worker relay pinned to US East (`aws:us-east-1`) via placement hint.
const ALLOWED_EXACT_HOSTS = new Set([
  "api.x.com",
  "api.twitter.com",
  "x.com",
  "twitter.com",
  "pscp.tv",
  "periscope.tv",
  "video.twimg.com",
  "pbs.twimg.com",
  "ton.twimg.com",
]);

const ALLOWED_SUFFIXES = [".x.com", ".twitter.com", ".pscp.tv", ".periscope.tv"];

const STRIP_REQ_HEADERS = new Set([
  "x-relay-target-host",
  "host",
  "connection",
  "keep-alive",
  "content-length",
  "true-client-ip",
  "x-real-ip",
  "cdn-loop",
]);

function isAllowedHost(host) {
  if (!host || /\s/.test(host)) return false;
  if (ALLOWED_EXACT_HOSTS.has(host)) return true;
  return ALLOWED_SUFFIXES.some((suffix) => host.endsWith(suffix));
}

async function relayRequest(request) {
  const url = new URL(request.url);
  if (url.pathname === "/__relay_health") {
    return Response.json({
      ok: true,
      colo: request.cf?.colo || null,
      country: request.cf?.country || null,
    });
  }

  const targetHost = (request.headers.get("x-relay-target-host") || "api.x.com")
    .trim()
    .toLowerCase();
  if (!isAllowedHost(targetHost)) {
    return new Response("Forbidden target host", { status: 403 });
  }

  const targetUrl = `https://${targetHost}${url.pathname}${url.search}`;
  const headers = new Headers();
  for (const [k, v] of request.headers.entries()) {
    const lower = k.toLowerCase();
    if (
      STRIP_REQ_HEADERS.has(lower) ||
      lower.startsWith("cf-") ||
      lower.startsWith("x-forwarded-") ||
      lower.startsWith("x-amzn-")
    ) {
      continue;
    }
    headers.set(k, v);
  }
  headers.set("host", targetHost);

  const init = {
    method: request.method,
    headers,
    redirect: "manual",
  };
  if (request.method !== "GET" && request.method !== "HEAD") {
    init.body = request.body;
  }

  const upstream = await fetch(targetUrl, init);
  const respHeaders = new Headers(upstream.headers);
  const loc = respHeaders.get("location");
  if (loc) {
    try {
      respHeaders.set("location", new URL(loc, targetUrl).toString());
    } catch {}
  }

  return new Response(upstream.body, {
    status: upstream.status,
    statusText: upstream.statusText,
    headers: respHeaders,
  });
}

export default {
  async fetch(request) {
    return relayRequest(request);
  },
};
