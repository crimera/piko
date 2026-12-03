# NewX Withheld Bypass: Optional Serverless API Relay

`NewX: Bypass withheld restrictions` unblocks withheld post tombstones and profile metadata out of the box via the configurable fallback API (`https://api.fxtwitter.com`).

For full unwithheld timelines, profiles, and **Audio Spaces** without running a system-wide VPN, deploy one of the included serverless relay templates in an unrestricted region (for example `us-east-1` or `eu-central-1`) and paste its HTTPS URL into **Piko Settings -> Content -> Withheld bypass -> API relay URL**.

## Included Relay Scripts

All templates are under [scripts/withheld-relay/](../scripts/withheld-relay/):

- [aws_lambda_relay.mjs](../scripts/withheld-relay/aws_lambda_relay.mjs): AWS Lambda Function URL handler (`Node.js 22.x`, zero external dependencies)
- [deploy_aws_lambda.ps1](../scripts/withheld-relay/deploy_aws_lambda.ps1): One-command Windows PowerShell AWS Lambda + Function URL deployment script
- [deploy_aws_lambda.sh](../scripts/withheld-relay/deploy_aws_lambda.sh): One-command Linux/macOS Bash AWS Lambda + Function URL deployment script
- [deno_relay.ts](../scripts/withheld-relay/deno_relay.ts): Deno Deploy handler
- [cloudflare_worker.js](../scripts/withheld-relay/cloudflare_worker.js): Cloudflare Worker handler

## Quick Deploy on AWS Lambda

Prerequisite: authenticated [AWS CLI v2](https://aws.amazon.com/cli/) (`aws configure` or `aws login`).

### Linux / macOS
```bash
chmod +x scripts/withheld-relay/deploy_aws_lambda.sh
./scripts/withheld-relay/deploy_aws_lambda.sh us-east-1
```

### Windows (PowerShell)
```powershell
.\scripts\withheld-relay\deploy_aws_lambda.ps1 -Region us-east-1
```

The script creates the minimal `AWSLambdaBasicExecutionRole` IAM role, packages and deploys `scripts/withheld-relay/aws_lambda_relay.mjs`, configures a public `FunctionUrl` (`AuthType: NONE`), and prints the HTTPS URL to paste into **API relay URL**.

## Supported Relayed Domains & Security Notes

- By default, **Selective on-demand relay** is enabled: normal timelines, analytics (`/1.1/jot/client_event`), badges, and unblocked profiles stay direct (`0` relay calls), while only withheld profiles, tweets, and blocked Audio Spaces replay through the relay (and single withheld posts/bios first try the free fallback lookup). Toggle **Selective on-demand relay** off in Piko settings if you want all non-streaming API traffic routed through the relay.
- Only explicitly allowlisted domains are forwarded (`*.x.com`, `*.twitter.com`, `*.pscp.tv`, `*.periscope.tv`, and `video.twimg.com`). Including `*.pscp.tv`, `*.periscope.tv`, and Media3 Spaces HLS streams allows X Audio Spaces (`proxsee.pscp.tv`, `guest.pscp.tv`, `signer.pscp.tv`, Periscope HLS) to resolve through the relay; requests to disallowed hosts return `403`.
- WebSocket upgrade and long-lived streaming endpoints (`chat-ws.*`, `/ws`, `/live-chat`, `/2/live_pipeline/`, Janus `GET` long-polling) bypass HTTP serverless relays cleanly; use the per-app `socks5://` / `http://` proxy option if live chat streams also need tunneling.
- Hop-by-hop and AWS forwarding headers (`host`, `x-relay-target-host`, `x-forwarded-*`, `x-amzn-*`, `cloudfront-*`, `content-length`) are stripped before forwarding upstream.
- Always deploy and use your own private endpoint; never share your deployment URL publicly since requests carry your session headers (`authorization`, `cookie`).
