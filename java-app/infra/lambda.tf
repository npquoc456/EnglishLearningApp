data "archive_file" "backend_zip" {
  type        = "zip"
  source_file = "${path.module}/../backend/handler.py"
  output_path = "${path.module}/.build/backend.zip"
}

resource "aws_cloudwatch_log_group" "lambda_api" {
  name              = "/aws/lambda/${var.project_name}-${var.environment}-api"
  retention_in_days = 14
}

data "aws_iam_policy_document" "lambda_assume_role" {
  statement {
    effect  = "Allow"
    actions = ["sts:AssumeRole"]

    principals {
      type        = "Service"
      identifiers = ["lambda.amazonaws.com"]
    }
  }
}

resource "aws_iam_role" "lambda_exec" {
  name               = "${var.project_name}-${var.environment}-lambda-role"
  assume_role_policy = data.aws_iam_policy_document.lambda_assume_role.json
}

data "aws_iam_policy_document" "lambda_least_privilege" {
  statement {
    sid    = "CloudWatchLogs"
    effect = "Allow"
    actions = [
      "logs:CreateLogStream",
      "logs:PutLogEvents",
    ]
    resources = ["${aws_cloudwatch_log_group.lambda_api.arn}:*"]
  }

  statement {
    sid    = "DynamoDBAppData"
    effect = "Allow"
    actions = [
      "dynamodb:GetItem",
      "dynamodb:PutItem",
      "dynamodb:UpdateItem",
      "dynamodb:DeleteItem",
      "dynamodb:Query",
    ]
    resources = [
      aws_dynamodb_table.app_data.arn,
      aws_dynamodb_table.flashcard_sessions.arn,
      aws_dynamodb_table.writing_reviews.arn,
      aws_dynamodb_table.streaks.arn,
    ]
  }

  statement {
    sid    = "SSMReadLlmKey"
    effect = "Allow"
    actions = [
      "ssm:GetParameter",
    ]
    resources = [
      "arn:aws:ssm:${var.aws_region}:${data.aws_caller_identity.current.account_id}:parameter${var.llm_api_key_param}",
    ]
  }

  statement {
    sid    = "S3AvatarsPrefix"
    effect = "Allow"
    actions = [
      "s3:GetObject",
      "s3:PutObject",
      "s3:DeleteObject",
    ]
    resources = ["${aws_s3_bucket.avatars.arn}/avatars/*"]
  }
}

resource "aws_iam_role_policy" "lambda_least_privilege" {
  name   = "${var.project_name}-${var.environment}-lambda-policy"
  role   = aws_iam_role.lambda_exec.id
  policy = data.aws_iam_policy_document.lambda_least_privilege.json
}

resource "aws_lambda_function" "api" {
  function_name = "${var.project_name}-${var.environment}-api"
  role          = aws_iam_role.lambda_exec.arn
  runtime       = "python3.12"
  architectures = ["arm64"]
  handler       = "handler.lambda_handler"
  memory_size   = 256
  timeout       = 30

  filename         = data.archive_file.backend_zip.output_path
  source_code_hash = data.archive_file.backend_zip.output_base64sha256

  environment {
    variables = {
      TABLE_NAME               = aws_dynamodb_table.app_data.name
      FLASHCARD_SESSIONS_TABLE = aws_dynamodb_table.flashcard_sessions.name
      WRITING_REVIEWS_TABLE    = aws_dynamodb_table.writing_reviews.name
      STREAKS_TABLE            = aws_dynamodb_table.streaks.name
      AVATARS_BUCKET           = aws_s3_bucket.avatars.bucket
      LLM_BASE_URL             = var.llm_base_url
      LLM_MODEL                = var.llm_model
      LLM_API_KEY_PARAM        = var.llm_api_key_param
    }
  }

  depends_on = [
    aws_cloudwatch_log_group.lambda_api,
    aws_iam_role_policy.lambda_least_privilege,
  ]
}
