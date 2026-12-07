# AWS Lambda Serverless Functions for POC 2 (Payment Reconciliation) and POC 4 (Settlement Clearing)
# Deployed alongside the AWS EC2 Banking Suite instance and invoked over HTTPS Function URLs.

resource "aws_iam_role" "banking_lambda_exec" {
  name = "enterprise-banking-lambda-exec-role"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Action = "sts:AssumeRole"
      Effect = "Allow"
      Principal = {
        Service = "lambda.amazonaws.com"
      }
    }]
  })
}

resource "aws_iam_role_policy_attachment" "banking_lambda_logs" {
  role       = aws_iam_role.banking_lambda_exec.name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AWSLambdaBasicExecutionRole"
}

resource "aws_lambda_function" "poc2_payment_reconcile" {
  function_name = "poc2-payment-reconcile-lambda"
  role          = aws_iam_role.banking_lambda_exec.arn
  runtime       = "java21"
  handler       = "com.banking.lambda.BankingLambdaHandler::handleRequest"
  filename      = "${path.module}/../../aws-lambda/target/banking-aws-lambda-1.0.0-SNAPSHOT.jar"
  memory_size   = 512
  timeout       = 15

  environment {
    variables = {
      BANKING_ELASTIC_INDEX = "poc2-payments"
      EC2_PORTAL_HOST       = aws_instance.banking_suite.public_ip
    }
  }
}

resource "aws_lambda_function_url" "poc2_payment_url" {
  function_name      = aws_lambda_function.poc2_payment_reconcile.function_name
  authorization_type = "NONE"
}

resource "aws_lambda_function" "poc4_settlement_clearing" {
  function_name = "poc4-settlement-clearing-lambda"
  role          = aws_iam_role.banking_lambda_exec.arn
  runtime       = "java21"
  handler       = "com.banking.lambda.BankingLambdaHandler::handleRequest"
  filename      = "${path.module}/../../aws-lambda/target/banking-aws-lambda-1.0.0-SNAPSHOT.jar"
  memory_size   = 512
  timeout       = 15

  environment {
    variables = {
      BANKING_ELASTIC_INDEX = "poc4-settlements"
      EC2_PORTAL_HOST       = aws_instance.banking_suite.public_ip
    }
  }
}

resource "aws_lambda_function_url" "poc4_settlement_url" {
  function_name      = aws_lambda_function.poc4_settlement_clearing.function_name
  authorization_type = "NONE"
}
