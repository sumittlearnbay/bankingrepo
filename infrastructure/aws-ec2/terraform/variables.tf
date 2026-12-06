variable "aws_region" {
  type    = string
  default = "us-east-1"
}

variable "instance_type" {
  type    = string
  default = "t3.xlarge"
}

variable "key_name" {
  type        = string
  description = "Existing EC2 KeyPair name for SSH access"
}

variable "allowed_cidr" {
  type    = string
  default = "0.0.0.0/0"
}
