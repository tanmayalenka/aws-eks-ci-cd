resource "kubernetes_namespace" "services" {
  for_each = toset(["document-service", "ai-service"])
  metadata {
    name = each.key
  }
}

resource "kubernetes_service_account" "document_service" {
  metadata {
    name      = "document-service-sa"
    namespace = kubernetes_namespace.services["document-service"].metadata[0].name
    annotations = {
      "eks.amazonaws.com/role-arn" = module.irsa_document_service.iam_role_arn
    }
  }
}

resource "kubernetes_service_account" "ai_service" {
  metadata {
    name      = "ai-service-sa"
    namespace = kubernetes_namespace.services["ai-service"].metadata[0].name
    annotations = {
      "eks.amazonaws.com/role-arn" = module.irsa_ai_service.iam_role_arn
    }
  }
}

provider "kubernetes" {
  host                   = module.eks.cluster_endpoint
  cluster_ca_certificate = base64decode(module.eks.cluster_certificate_authority_data)

  exec {
    api_version = "client.authentication.k8s.io/v1beta1"
    command     = "aws"
    args        = ["eks", "get-token", "--cluster-name", module.eks.cluster_name]
  }
}