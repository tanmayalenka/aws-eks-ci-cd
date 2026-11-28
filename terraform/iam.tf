# ---- document-service: S3 read/write on a specific prefix ----
data "aws_iam_policy_document" "document_s3" {
  statement {
    effect = "Allow"
    actions = [
      "s3:PutObject",
      "s3:GetObject",
      "s3:DeleteObject",
      "s3:ListBucket",
    ]
    resources = [
      aws_s3_bucket.documents.arn,
      "${aws_s3_bucket.documents.arn}/documents/*",
    ]
  }
}

resource "aws_iam_policy" "document_s3" {
  name   = "${var.cluster_name}-document-s3"
  policy = data.aws_iam_policy_document.document_s3.json
}

module "irsa_document_service" {
  source  = "terraform-aws-modules/iam/aws//modules/iam-role-for-service-accounts-eks"
  version = "~> 5.0"

  role_name = "${var.cluster_name}-document-service"

  role_policy_arns = {
    s3 = aws_iam_policy.document_s3.arn
  }

  oidc_providers = {
    main = {
      provider_arn               = module.eks.oidc_provider_arn
      namespace_service_accounts = ["document-service:document-service-sa"]
    }
  }
}

# ---- ai-service: Bedrock InvokeModel + optional S3 read ----
data "aws_iam_policy_document" "ai_bedrock" {
  statement {
    effect    = "Allow"
    actions   = ["bedrock:InvokeModel", "bedrock:InvokeModelWithResponseStream"]
    resources = [
      "arn:aws:bedrock:${var.region}::foundation-model/anthropic.claude-3-5-sonnet-20241022-v2:0"
    ]
  }
}

resource "aws_iam_policy" "ai_bedrock" {
  name   = "${var.cluster_name}-ai-bedrock"
  policy = data.aws_iam_policy_document.ai_bedrock.json
}

module "irsa_ai_service" {
  source  = "terraform-aws-modules/iam/aws//modules/iam-role-for-service-accounts-eks"
  version = "~> 5.0"

  role_name = "${var.cluster_name}-ai-service"

  role_policy_arns = {
    bedrock = aws_iam_policy.ai_bedrock.arn
  }

  oidc_providers = {
    main = {
      provider_arn               = module.eks.oidc_provider_arn
      namespace_service_accounts = ["ai-service:ai-service-sa"]
    }
  }
}