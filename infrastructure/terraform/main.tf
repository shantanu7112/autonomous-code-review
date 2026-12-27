# Placeholder for production readiness (after Phase 4). Intended resources: ACR, Container Apps, PostgreSQL Flexible Server,
# Azure Cache for Redis, Key Vault, Blob Storage, Log Analytics + Application Insights.
terraform {
  required_version = ">= 1.6"
  required_providers {
    azurerm = { source = "hashicorp/azurerm", version = "~> 3.100" }
  }
}

provider "azurerm" {
  features {}
}

variable "location" {
  type    = string
  default = "centralindia"
}

resource "azurerm_resource_group" "main" {
  name     = "rg-code-review"
  location = var.location
}
