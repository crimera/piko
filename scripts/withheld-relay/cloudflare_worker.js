// Optional Cloudflare Worker relay (note: outbound egress region depends on Cloudflare PoP routing).
const ALLOWED_EXACT_HOSTS = new Set([
  "api.x.com",
  "api.twitter.com",
  "x.com",
  "twitter.com",
  "pscp.tv",
  "periscope.tv",
  "video.twimg.com",
]);

const ALLOWED_SUFFIXES = [".x.com", ".twitter.com", ".pscp.tv", ".periscope.tv"];

function isAllowedHost(host) {
  if (!host || /\s/.test(host)) return false;
  if (ALLOWED_EXACT_HOSTS.has(host)) return true;
  return ALLOWED_SUFFIXES.some((suffix) => host.endsWith(suffix));
}

export default {
  async fetch(request) {
    const url = new URL(request.url);
    const targetHost = (request.headers.get("x-relay-target-host") || "api.x.com").trim().toLowerCase();
    if (!isAllowedHost(targetHost)) {
      return new Response("Forbidden target host", { status: 403 });
    }

    const targetUrl = `https://${targetHost}${url.pathname}${url.search}`;
    const headers = new Headers(request.headers);
    headers.set("host", targetHost);
    headers.delete("x-relay-target-host");

    const init = {
      method: request.method,
      headers,
      redirect: "manual",
    };
    if (request.method !== "GET" && request.method !== "HEAD") {
      init.body = request.body;
    }

    return fetch(targetUrl, init);
  },
};
