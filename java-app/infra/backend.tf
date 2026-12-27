terraform {
  required_version = ">= 1.10.0"

  backend "s3" {
    bucket       = "nt118-project"
    key          = "english-learning-app/dev/terraform.tfstate"
    region       = "ap-southeast-2"
    encrypt      = true
    use_lockfile = true
  }
}
