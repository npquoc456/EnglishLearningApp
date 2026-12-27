data "aws_caller_identity" "current" {}

data "aws_cognito_user_pool" "existing" {
  user_pool_id = var.existing_cognito_user_pool_id
}

resource "aws_cognito_user_pool_client" "android" {
  name         = "${var.project_name}-${var.environment}-android-client"
  user_pool_id = data.aws_cognito_user_pool.existing.id

  generate_secret               = false
  prevent_user_existence_errors = "ENABLED"
  enable_token_revocation       = true

  supported_identity_providers = ["COGNITO", "Google"]

  explicit_auth_flows = [
    "ALLOW_USER_PASSWORD_AUTH",
    "ALLOW_REFRESH_TOKEN_AUTH",
    "ALLOW_USER_SRP_AUTH",
  ]

  allowed_oauth_flows_user_pool_client = true
  allowed_oauth_flows                  = ["code"]
  allowed_oauth_scopes                 = ["openid", "email", "profile"]

  callback_urls = var.android_callback_urls
  logout_urls   = var.android_logout_urls

  access_token_validity  = 60
  id_token_validity      = 60
  refresh_token_validity = 30

  token_validity_units {
    access_token  = "minutes"
    id_token      = "minutes"
    refresh_token = "days"
  }
}
