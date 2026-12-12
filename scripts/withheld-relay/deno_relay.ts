// Deploy on Deno Deploy (https://dash.deno.com) — US/EU egress IP, zero VPN needed.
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

function isAllowedHost(host: string): boolean {
  if (!host || /\s/.test(host)) return false;
  if (ALLOWED_EXACT_HOSTS.has(host)) return true;
  return ALLOWED_SUFFIXES.some((suffix) => host.endsWith(suffix));
}

Deno.serve(async (req: Request): Promise<Response> => {
  const url = new URL(req.url);
  const targetHost = (req.headers.get("x-relay-target-host") || "api.x.com").trim().toLowerCase();
  if (!isAllowedHost(targetHost)) {
    return new Response("Forbidden target host", { status: 403 });
  }

  const targetUrl = `https://${targetHost}${url.pathname}${url.search}`;
  const headers = new Headers(req.headers);
  headers.set("host", targetHost);
  headers.delete("x-relay-target-host");
  headers.delete("cf-connecting-ip");
  headers.delete("x-forwarded-for");
  headers.delete("x-real-ip");

  const init: RequestInit = {
    method: req.method,
    headers,
    redirect: "manual",
  };
  if (req.method !== "GET" && req.method !== "HEAD") {
    init.body = req.body;
  }

  return fetch(targetUrl, init);
});
