variable "kubeconfig_path" {
  description = "Pfad zur lokalen kubeconfig"
  type        = string
  default     = "~/.kube/config"
}

variable "kube_context" {
  description = "Kubernetes-Kontext des lokalen kind-Clusters"
  type        = string
  default     = "kind-compliance-dev"
}

variable "target_namespace" {
  description = "Namespace fuer die zu pruefenden Test-Workloads"
  type        = string
  default     = "target-zone"
}
