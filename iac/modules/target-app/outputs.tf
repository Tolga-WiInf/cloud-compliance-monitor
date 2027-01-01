output "service_name" {
  value = kubernetes_service.this.metadata[0].name
}

output "service_url" {
  value = "http://${kubernetes_service.this.metadata[0].name}.${var.namespace}.svc.cluster.local:8080${var.probe_path}"
}
