output "ec2_public_ip" {
  value = aws_instance.banking_suite.public_ip
}

output "suite_portal_url" {
  value = "http://${aws_instance.banking_suite.public_ip}/"
}

output "api_gateway_url" {
  value = "http://${aws_instance.banking_suite.public_ip}:8080"
}

output "grafana_url" {
  value = "http://${aws_instance.banking_suite.public_ip}/grafana/"
}
