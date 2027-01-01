variable "name" {
  description = "Name des Deployments und Services"
  type        = string
}

variable "namespace" {
  description = "Ziel-Namespace fuer den Workload"
  type        = string
}

variable "image" {
  description = "Container-Image inkl. Tag"
  type        = string
}

variable "container_port" {
  description = "Interner Container-Port"
  type        = number
  default     = 8080
}

variable "compliance_profile" {
  description = "Label fuer das Testszenario (compliant | non-compliant | flaky)"
  type        = string
}

variable "probe_path" {
  description = "HTTP-Pfad fuer den Compliance-Scanner-Check"
  type        = string
  default     = "/health"
}

variable "enable_security_context" {
  description = "Aktiviert gehaerteten SecurityContext (Non-Root, ReadOnlyRootFS)"
  type        = bool
  default     = true
}

variable "run_as_non_root" {
  type    = bool
  default = true
}

variable "run_as_user" {
  type    = number
  default = 1000
}

variable "read_only_root_filesystem" {
  type    = bool
  default = true
}

variable "set_resource_limits" {
  description = "Setzt CPU- und Memory-Requests/-Limits (CIS-K8S-03)"
  type        = bool
  default     = true
}

variable "command" {
  type    = list(string)
  default = null
}

variable "args" {
  type    = list(string)
  default = null
}

variable "env_vars" {
  type    = map(string)
  default = {}
}

variable "config_map_name" {
  description = "Optionaler ConfigMap-Name zum Mounten unter /app (read-only)"
  type        = string
  default     = null
}
