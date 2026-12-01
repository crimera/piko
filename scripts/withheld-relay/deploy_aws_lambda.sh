#!/usr/bin/env bash
set -euo pipefail

REGION="${1:-us-east-1}"
FUNCTION_NAME="${2:-piko-x-api-relay}"
ROLE_NAME="${3:-piko-x-api-relay-role}"

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SOURCE_JS="${SCRIPT_DIR}/aws_lambda_relay.mjs"

if ! command -v aws >/dev/null 2>&1; then
  echo "Error: aws CLI is required." >&2
  exit 1
fi

if [[ ! -f "${SOURCE_JS}" ]]; then
  echo "Error: missing ${SOURCE_JS}" >&2
  exit 1
fi

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "${TMP_DIR}"' EXIT

cp "${SOURCE_JS}" "${TMP_DIR}/index.mjs"
ZIP_PATH="${TMP_DIR}/function.zip"
if command -v zip >/dev/null 2>&1; then
  (cd "${TMP_DIR}" && zip -q "${ZIP_PATH}" index.mjs)
else
  python3 -c "import zipfile; z = zipfile.ZipFile('${ZIP_PATH}', 'w', zipfile.ZIP_DEFLATED); z.write('${TMP_DIR}/index.mjs', 'index.mjs'); z.close()"
fi

echo "Checking AWS credentials..."
aws sts get-caller-identity --output text >/dev/null

ROLE_ARN="$(aws iam get-role --role-name "${ROLE_NAME}" --query 'Role.Arn' --output text 2>/dev/null || true)"
if [[ -z "${ROLE_ARN}" ]]; then
  echo "Creating IAM role ${ROLE_NAME}..."
  ROLE_ARN="$(aws iam create-role \
    --role-name "${ROLE_NAME}" \
    --assume-role-policy-document '{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":{"Service":"lambda.amazonaws.com"},"Action":"sts:AssumeRole"}]}' \
    --query 'Role.Arn' \
    --output text)"
  aws iam attach-role-policy \
    --role-name "${ROLE_NAME}" \
    --policy-arn "arn:aws:iam::aws:policy/service-role/AWSLambdaBasicExecutionRole" >/dev/null
  echo "Waiting 10s for IAM role propagation..."
  sleep 10
fi

if aws lambda get-function --function-name "${FUNCTION_NAME}" --region "${REGION}" >/dev/null 2>&1; then
  echo "Updating Lambda function ${FUNCTION_NAME} in ${REGION}..."
  aws lambda update-function-code \
    --function-name "${FUNCTION_NAME}" \
    --zip-file "fileb://${ZIP_PATH}" \
    --region "${REGION}" >/dev/null
  aws lambda wait function-updated --function-name "${FUNCTION_NAME}" --region "${REGION}"
  aws lambda update-function-configuration \
    --function-name "${FUNCTION_NAME}" \
    --runtime nodejs22.x \
    --timeout 15 \
    --memory-size 256 \
    --region "${REGION}" >/dev/null
else
  echo "Creating Lambda function ${FUNCTION_NAME} in ${REGION}..."
  aws lambda create-function \
    --function-name "${FUNCTION_NAME}" \
    --runtime nodejs22.x \
    --architectures arm64 \
    --role "${ROLE_ARN}" \
    --handler index.handler \
    --timeout 15 \
    --memory-size 256 \
    --zip-file "fileb://${ZIP_PATH}" \
    --region "${REGION}" >/dev/null
fi

aws lambda wait function-active-v2 --function-name "${FUNCTION_NAME}" --region "${REGION}"

FUNC_URL="$(aws lambda get-function-url-config --function-name "${FUNCTION_NAME}" --region "${REGION}" --query 'FunctionUrl' --output text 2>/dev/null || true)"
if [[ -z "${FUNC_URL}" || "${FUNC_URL}" == "None" ]]; then
  echo "Creating Function URL..."
  FUNC_URL="$(aws lambda create-function-url-config \
    --function-name "${FUNCTION_NAME}" \
    --auth-type NONE \
    --region "${REGION}" \
    --query 'FunctionUrl' \
    --output text)"
fi

aws lambda add-permission \
  --function-name "${FUNCTION_NAME}" \
  --statement-id FunctionUrlAllowPublicAccess \
  --action lambda:InvokeFunctionUrl \
  --principal "*" \
  --function-url-auth-type NONE \
  --region "${REGION}" >/dev/null 2>&1 || true

aws lambda add-permission \
  --function-name "${FUNCTION_NAME}" \
  --statement-id FunctionAllowPublicUrlInvoke \
  --action lambda:InvokeFunction \
  --principal "*" \
  --invoked-via-function-url \
  --region "${REGION}" >/dev/null 2>&1 || true

echo ""
echo "Deployed successfully!"
echo "Paste this into Piko Settings -> Content -> Withheld bypass -> API relay URL:"
echo "${FUNC_URL%/}"
