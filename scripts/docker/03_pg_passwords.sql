\set ON_ERROR_STOP on
\getenv server_password PG_SERVER_PASSWORD
\getenv admin_password PG_ADMIN_PASSWORD
\getenv readonly_password PG_READONLY_PASSWORD
BEGIN;
SET LOCAL password_encryption = 'scram-sha-256';
ALTER ROLE yah_server PASSWORD :'server_password';
ALTER ROLE yah_admin PASSWORD :'admin_password';
ALTER ROLE yah_readonly PASSWORD :'readonly_password';
COMMIT;
