output "target_namespace" {
  value = kubernetes_namespace.target_zone.metadata[0].name
}

output "target_endpoints" {
  value = {
    compliant_app     = module.compliant_app.service_url
    non_compliant_app = module.non_compliant_app.service_url
    flaky_target      = module.flaky_target.service_url
  }
}
