resource "kubernetes_namespace" "target_zone" {
  metadata {
    name = var.target_namespace
    labels = {
      "compliance.monitor/scope"     = "audited"
      "app.kubernetes.io/managed-by" = "terraform"
    }
  }
}

resource "kubernetes_config_map" "target_scripts" {
  metadata {
    name      = "target-scripts"
    namespace = kubernetes_namespace.target_zone.metadata[0].name
  }

  data = {
    "compliant.py" = file("${path.module}/scripts/compliant.py")
    "flaky.py"     = file("${path.module}/scripts/flaky.py")
  }
}

module "compliant_app" {
  source = "./modules/target-app"

  name                    = "compliant-app"
  namespace               = kubernetes_namespace.target_zone.metadata[0].name
  image                   = "python:3.12-alpine"
  container_port          = 8080
  compliance_profile      = "compliant"
  probe_path              = "/health"
  enable_security_context = true
  run_as_non_root         = true
  run_as_user             = 1000
  read_only_root_filesystem = true
  set_resource_limits     = true
  command                 = ["python3", "-B", "/app/compliant.py"]
  config_map_name         = kubernetes_config_map.target_scripts.metadata[0].name
}

module "non_compliant_app" {
  source = "./modules/target-app"

  name                    = "non-compliant-app"
  namespace               = kubernetes_namespace.target_zone.metadata[0].name
  image                   = "nginx:latest"
  container_port          = 80
  compliance_profile      = "non-compliant"
  probe_path              = "/"
  enable_security_context = false
  set_resource_limits     = false
}

module "flaky_target" {
  source = "./modules/target-app"

  name                      = "flaky-target"
  namespace                 = kubernetes_namespace.target_zone.metadata[0].name
  image                     = "python:3.12-alpine"
  container_port            = 8080
  compliance_profile        = "flaky"
  probe_path                = "/health"
  enable_security_context   = true
  run_as_non_root           = true
  run_as_user               = 1000
  read_only_root_filesystem = true
  set_resource_limits       = true
  command                   = ["python3", "-B", "/app/flaky.py"]
  config_map_name           = kubernetes_config_map.target_scripts.metadata[0].name
  env_vars = {
    FLAKY_DELAY_SECONDS = "3.0"
  }
}
