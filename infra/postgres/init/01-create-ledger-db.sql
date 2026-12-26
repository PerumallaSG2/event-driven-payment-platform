-- The databases of ledger-service, payment-processor and loan-service (payment-api uses POSTGRES_DB=payments). Runs
-- once, on an empty data volume; on an older volume, create the missing one yourself, e.g. for loan-service:
--   docker exec payment-postgres createdb -U app loans
CREATE DATABASE ledger OWNER app;
CREATE DATABASE processor OWNER app;
CREATE DATABASE loans OWNER app;
