# NewX Withheld Bypass: Optional Serverless API Relay

`NewX: Bypass withheld restrictions` works out of the box for withheld post tombstones and profile metadata via the configurable fallback API (`https://api.fxtwitter.com`).

For full unwithheld timelines and profile feeds without running a system-wide VPN, you can deploy a personal HTTPS relay in any non-restricted region and paste its URL into **Piko Settings -> Content -> Withheld bypass -> API relay URL**.

## Security & Privacy Notes

- Only forward traffic for allowed X API hosts (`api.x.com`, `api.twitter.com`, `x.com`, `twitter.com`).
- Strip hop-by-hop headers (`host`, `connection`, `content-length`, `transfer-encoding`, `accept-encoding`) and overwrite `host` with the validated `X-Relay-Target-Host`.
- Run your own private endpoint; never share personal deployment URLs publicly since requests carry your session headers (`authorization`, `cookie`).

## AWS Lambda Function URL (`Node.js 20.x`)

Create a Lambda function in a region without the restriction (for example `us-east-1`), enable **Function URL** (`Auth type: NONE`), and deploy `index.mjs`:

```javascript
const ALLOWED_HOSTS = new Set(["api.x.com", "api.twitter.com", "x.com", "twitter.com"]);
const HOP_BY_HOP = new Set([
  "host",
  "connection",
  "keep-alive",
  "proxy-authenticate",
  "proxy-authorization",
  "te",
  "trailer",
  "transfer-encoding",
  "upgrade",
  "content-length",
  "accept-encoding",
  "x-forwarded-for",
  "x-forwarded-host",
  "x-forwarded-port",
  "x-forwarded-proto",
  "x-amzn-trace-id",
  "x-relay-target-host",
]);

export const handler = async (event) => {
  const headers = event.headers || {};
  const targetHost = String(
    headers["x-relay-target-host"] || headers["X-Relay-Target-Host"] || "api.x.com"
  )
    .trim()
    .toLowerCase();

  if (!ALLOWED_HOSTS.has(targetHost)) {
    return { statusCode: 403, body: "Forbidden target host" };
  }

  const rawPath = event.rawPath || "/";
  const rawQuery = event.rawQueryString ? `?${event.rawQueryString}` : "";
  const upstreamUrl = `https://${targetHost}${rawPath}${rawQuery}`;

  const outgoingHeaders = new Headers();
  for (const [k, v] of Object.entries(headers)) {
    if (v == null) continue;
    const lower = k.toLowerCase();
    if (!HOP_BY_HOP.has(lower)) {
      outgoingHeaders.set(k, v);
    }
  }
  outgoingHeaders.set("host", targetHost);

  const method = event.requestContext?.http?.method || event.httpMethod || "GET";
  const body =
    method !== "GET" && method !== "HEAD" && event.body != null
      ? event.isBase64Encoded
        ? Buffer.from(event.body, "base64")
        : event.body
      : undefined;

  const upstreamRes = await fetch(upstreamUrl, {
    method,
    headers: outgoingHeaders,
    body,
    redirect: "manual",
  });

  const resHeaders = {};
  upstreamRes.headers.forEach((value, key) => {
    const lower = key.toLowerCase();
    if (lower !== "content-encoding" && lower !== "content-length" && lower !== "transfer-encoding") {
      resHeaders[key] = value;
    }
  });

  const buf = Buffer.from(await upstreamRes.arrayBuffer());
  const contentType = upstreamRes.headers.get("content-type") || "";
  const isText = /json|text|javascript|xml|form-urlencoded/i.test(contentType);

  return {
    statusCode: upstreamRes.status,
    headers: resHeaders,
    body: isText ? buf.toString("utf8") : buf.toString("base64"),
    isBase64Encoded: !isText,
  };
};
```
