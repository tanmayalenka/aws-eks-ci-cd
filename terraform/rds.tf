resource "aws_db_subnet_group" "rds" {
  name       = "${var.cluster_name}-rds"
  subnet_ids = module.vpc.private_subnets
}

resource "aws_security_group" "rds" {
  name   = "${var.cluster_name}-rds"
  vpc_id = module.vpc.vpc_id

  ingress {
    from_port       = 5432
    to_port         = 5432
    protocol        = "tcp"
    security_groups = [module.eks.node_security_group_id]
  }
}

module "rds" {
  source  = "terraform-aws-modules/rds/aws"
  version = "~> 7.0"

  identifier = "${var.cluster_name}-postgres"

  engine         = "postgres"
  engine_version = "16.13"
  family         = "postgres16"
  instance_class = "db.t3.medium"

  allocated_storage = 20
  storage_encrypted = true

  db_name  = "appdb"
  username = "appuser"
  password_wo = var.db_password          # v7 uses write-only attribute
  password_wo_version = 1

  db_subnet_group_name   = aws_db_subnet_group.rds.name
  vpc_security_group_ids = [aws_security_group.rds.id]

  multi_az            = false            # true for prod
  publicly_accessible = false

  skip_final_snapshot = true
}