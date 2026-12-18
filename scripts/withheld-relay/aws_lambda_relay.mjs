// AWS Lambda Function URL (Node.js 20.x / 22.x, zero external dependencies).
// Deploy in a non-restricted region such as us-east-1 (N. Virginia) or eu-central-1 (Frankfurt).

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

const HOP_BY_HOP_HEADERS = new Set([
  "connection",
  "keep-alive",
  "proxy-authenticate",
  "proxy-authorization",
  "te",
  "trailer",
  "transfer-encoding",
  "upgrade",
  "content-encoding",
  "content-length",
  "host",
]);

function isAllowedHost(host) {
  if (!host || /\s/.test(host)) return false;
  if (ALLOWED_EXACT_HOSTS.has(host)) return true;
  return ALLOWED_SUFFIXES.some((suffix) => host.endsWith(suffix));
}

export const handler = async (event) => {
  const http = event?.requestContext?.http || {};
  const method = (http.method || "GET").toUpperCase();
  const rawPath = event?.rawPath || "/";
  const rawQuery = event?.rawQueryString || "";

  const inHeaders = event?.headers || {};
  const targetHost = String(
    inHeaders["x-relay-target-host"] || inHeaders["X-Relay-Target-Host"] || "api.x.com"
  )
    .trim()
    .toLowerCase();

  if (!isAllowedHost(targetHost)) {
    return {
      statusCode: 403,
      headers: { "content-type": "text/plain" },
      body: "Forbidden target host",
    };
  }

  const targetUrl = `https://${targetHost}${rawPath}${rawQuery ? `?${rawQuery}` : ""}`;
  const outHeaders = new Headers();

  for (const [k, v] of Object.entries(inHeaders)) {
    const lower = k.toLowerCase();
    if (
      lower === "x-relay-target-host" ||
      lower === "host" ||
      lower === "content-length" ||
      lower === "x-forwarded-for" ||
      lower === "x-forwarded-host" ||
      lower === "x-forwarded-proto" ||
      lower === "x-forwarded-port" ||
      lower.startsWith("x-amzn-") ||
      lower.startsWith("cloudfront-")
    ) {
      continue;
    }
    if (v != null) {
      outHeaders.set(k, String(v));
    }
  }
  outHeaders.set("host", targetHost);

  // AWS Lambda Function URL v2 payload puts incoming cookies in event.cookies.
  if (Array.isArray(event?.cookies) && event.cookies.length > 0 && !outHeaders.has("cookie")) {
    outHeaders.set("cookie", event.cookies.join("; "));
  }

  const init = {
    method,
    headers: outHeaders,
    redirect: "manual",
  };

  if (method !== "GET" && method !== "HEAD" && event?.body != null) {
    init.body = event.isBase64Encoded
      ? Buffer.from(event.body, "base64")
      : event.body;
  }

  const upstream = await fetch(targetUrl, init);
  const contentType = (upstream.headers.get("content-type") || "").toLowerCase();
  if (
    contentType.includes("text/event-stream") ||
    contentType.includes("application/x-ndjson")
  ) {
    await upstream.body?.cancel();
    return {
      statusCode: 501,
      headers: { "content-type": "text/plain" },
      body: "Streaming endpoints are not supported on buffered Lambda relay",
    };
  }

  const respHeaders = {};
  for (const [k, v] of upstream.headers.entries()) {
    const lower = k.toLowerCase();
    if (HOP_BY_HOP_HEADERS.has(lower) || lower === "set-cookie") {
      continue;
    }
    if (lower === "location") {
      try {
        respHeaders[k] = new URL(v, targetUrl).toString();
        continue;
      } catch {
      }
    }
    respHeaders[k] = v;
  }

  const cookies =
    typeof upstream.headers.getSetCookie === "function"
      ? upstream.headers.getSetCookie()
      : [];

  const buf = Buffer.from(await upstream.arrayBuffer());
  return {
    statusCode: upstream.status,
    headers: respHeaders,
    cookies,
    body: buf.toString("base64"),
    isBase64Encoded: true,
  };
};
