variable "aws_region" {
  description = "AWS region for deploying all resources."
  type        = string
  default     = "ap-southeast-2"
}

variable "project_name" {
  description = "Project prefix used for naming AWS resources."
  type        = string
  default     = "nt118-english-learning"
}

variable "environment" {
  description = "Deployment environment name."
  type        = string
  default     = "dev"
}

variable "existing_cognito_user_pool_id" {
  description = "Existing Cognito User Pool ID (read-only reference, includes Google IdP)."
  type        = string
  default     = "ap-southeast-2_4DsFdIB52"
}

variable "existing_cognito_domain" {
  description = "Existing Cognito Hosted UI domain prefix."
  type        = string
  default     = "weblabhub-dev-5c559058"
}

variable "android_callback_urls" {
  description = "OAuth2 callback URLs registered for the Android app client."
  type        = list(string)
  default     = ["englishlearning://auth/callback"]
}

variable "android_logout_urls" {
  description = "OAuth2 logout URLs registered for the Android app client."
  type        = list(string)
  default     = ["englishlearning://auth/logout"]
}
