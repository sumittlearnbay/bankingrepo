# AWS EC2 Deployment Guide — Enterprise Banking Suite (All 6 POCs)

Deploys all 6 Spring Boot 4 / Java 21 microservices, the Spring WebFlux Reactive streaming service (`:8088`), Spring Cloud API Gateway (`:8080`), 6 React 19 Hooks UIs, PostgreSQL 17, Redis 7, Kafka KRaft, Keycloak 26, Prometheus, Tempo, and Grafana on a single AWS EC2 host.

## 1. Recommended EC2 Sizing & Security Group
- **Instance Type:** `t3.xlarge` (4 vCPU, 16 GB RAM) or `m6i.xlarge` with `40 GB gp3` EBS volume (user-data adds a `4 GB` swap file)
- **OS:** Amazon Linux 2023 or Ubuntu 24.04 LTS
- **Security Group Inbound Ports:** `22` (SSH), `80` (Nginx unified UI/API proxy), `8080` (API Gateway), `3000` (Grafana)

## 2. Option A — Terraform One-Command Provisioning
```bash
cd infrastructure/aws-ec2/terraform
terraform init
terraform apply -var="key_name=<your-aws-keypair>"
```

## 3. Option B — Existing EC2 Instance (SSH Deploy)
```powershell
# From Windows PowerShell:
.\infrastructure\aws-ec2\deploy-ec2.ps1 -Ec2Host ec2-user@<EC2_PUBLIC_IP> -KeyPath C:\path\to\key.pem
```
Or from Linux/macOS:
```bash
./infrastructure/aws-ec2/deploy-ec2.sh ec2-user@<EC2_PUBLIC_IP> ~/.ssh/key.pem
```

## 4. EC2 Reverse Proxy URLs (Port 80 via [`nginx-ec2.conf`](nginx-ec2.conf))
- **Landing Index:** `http://<EC2_PUBLIC_IP>/`
- **POC 1–6 React Hooks UIs:** `http://<EC2_PUBLIC_IP>/poc1/` ... `/poc6/`
- **API Gateway & SSE Streams:** `http://<EC2_PUBLIC_IP>/api/...` (`proxy_buffering off` for WebFlux `Flux` SSE)
- **Grafana:** `http://<EC2_PUBLIC_IP>/grafana/` (`admin` / `admin`)
- **Keycloak:** `http://<EC2_PUBLIC_IP>/auth/` (`admin` / `admin`)
