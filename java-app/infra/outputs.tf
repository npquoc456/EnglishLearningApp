output "api_base_url" {
  description = "Base URL of the deployed HTTP API Gateway."
  value       = aws_apigatewayv2_stage.default.invoke_url
}

output "cognito_user_pool_id" {
  description = "Existing Cognito User Pool ID."
  value       = data.aws_cognito_user_pool.existing.id
}

output "cognito_android_client_id" {
  description = "Dedicated Android App Client ID created in the existing Cognito User Pool."
  value       = aws_cognito_user_pool_client.android.id
}

output "cognito_hosted_ui_domain" {
  description = "Cognito Hosted UI domain URL."
  value       = "https://${var.existing_cognito_domain}.auth.${var.aws_region}.amazoncognito.com"
}

output "cognito_google_authorize_url_template" {
  description = "OAuth2 PKCE authorize URL template for Google sign-in via Cognito Hosted UI."
  value       = "https://${var.existing_cognito_domain}.auth.${var.aws_region}.amazoncognito.com/oauth2/authorize?identity_provider=Google&response_type=code&client_id=${aws_cognito_user_pool_client.android.id}&redirect_uri=${urlencode(var.android_callback_urls[0])}&scope=openid+email+profile&code_challenge_method=S256&code_challenge=<CODE_CHALLENGE>&state=<STATE>"
}

output "dynamodb_table_name" {
  description = "DynamoDB table storing user profiles, flashcards, and attempts."
  value       = aws_dynamodb_table.app_data.name
}

output "flashcard_sessions_table_name" {
  description = "DynamoDB table storing flashcard practice sessions for analytics."
  value       = aws_dynamodb_table.flashcard_sessions.name
}

output "writing_reviews_table_name" {
  description = "DynamoDB table storing AI writing evaluation history."
  value       = aws_dynamodb_table.writing_reviews.name
}

output "streaks_table_name" {
  description = "DynamoDB table storing daily learning streaks and reminder settings."
  value       = aws_dynamodb_table.streaks.name
}

output "llm_model" {
  description = "LLM model used by the writing evaluation endpoint."
  value       = var.llm_model
}

output "avatars_bucket_name" {
  description = "Private S3 bucket storing user avatars."
  value       = aws_s3_bucket.avatars.bucket
}

output "terraform_state_bucket" {
  description = "S3 bucket storing Terraform remote state."
  value       = "nt118-project"
}
