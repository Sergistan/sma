-- Расширение нужно, чтобы gen_random_uuid() работал в журнале изменений.
CREATE EXTENSION IF NOT EXISTS "pgcrypto";