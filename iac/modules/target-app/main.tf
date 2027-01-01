locals {
  common_labels = {
    app                          = var.name
    "compliance.monitor/profile" = var.compliance_profile
    "app.kubernetes.io/managed-by" = "terraform"
  }
}

resource "kubernetes_deployment" "this" {
  metadata {
    name      = var.name
    namespace = var.namespace
    labels    = local.common_labels
    annotations = {
      "compliance.monitor/probe-path" = var.probe_path
    }
  }

  spec {
    replicas = 1

    selector {
      match_labels = {
        app = var.name
      }
    }

    template {
      metadata {
        labels = local.common_labels
      }

      spec {
        automount_service_account_token = false

        container {
          name    = var.name
          image   = var.image
          command = var.command
          args    = var.args

          port {
            container_port = var.container_port
          }

          dynamic "env" {
            for_each = var.env_vars
            content {
              name  = env.key
              value = env.value
            }
          }

          dynamic "security_context" {
            for_each = var.enable_security_context ? [1] : []
            content {
              run_as_non_root            = var.run_as_non_root
              run_as_user                = var.run_as_user
              read_only_root_filesystem  = var.read_only_root_filesystem
              allow_privilege_escalation = false
            }
          }

          dynamic "resources" {
            for_each = var.set_resource_limits ? [1] : []
            content {
              requests = {
                cpu    = "50m"
                memory = "64Mi"
              }
              limits = {
                cpu    = "200m"
                memory = "128Mi"
              }
            }
          }

          dynamic "volume_mount" {
            for_each = var.config_map_name != null ? [1] : []
            content {
              name       = "app-scripts"
              mount_path = "/app"
              read_only  = true
            }
          }

          readiness_probe {
            tcp_socket {
              port = var.container_port
            }
            initial_delay_seconds = 2
            period_seconds        = 5
          }
        }

        dynamic "volume" {
          for_each = var.config_map_name != null ? [1] : []
          content {
            name = "app-scripts"
            config_map {
              name = var.config_map_name
            }
          }
        }
      }
    }
  }
}

resource "kubernetes_service" "this" {
  metadata {
    name      = var.name
    namespace = var.namespace
    labels    = local.common_labels
    annotations = {
      "compliance.monitor/probe-path" = var.probe_path
    }
  }

  spec {
    selector = {
      app = var.name
    }

    port {
      name        = "http"
      port        = 8080
      target_port = var.container_port
    }

    type = "ClusterIP"
  }
}
