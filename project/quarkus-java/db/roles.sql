-- Run as the database operator on an isolated copy first. Roles must already exist.
-- psql -v ON_ERROR_STOP=1 -v migration_role=smartseat_migration -v runtime_role=smartseat_runtime -f roles.sql
BEGIN;

SELECT set_config('smartseat.migration_role', :'migration_role', true),
       set_config('smartseat.runtime_role', :'runtime_role', true);

DO $$
DECLARE
    migration_role name := current_setting('smartseat.migration_role');
    runtime_role name := current_setting('smartseat.runtime_role');
    object_name name;
BEGIN
    IF runtime_role = migration_role OR pg_has_role(runtime_role, migration_role, 'MEMBER') THEN
        RAISE EXCEPTION 'Runtime role must be distinct and have no migration role membership';
    END IF;
    IF EXISTS (SELECT FROM pg_roles WHERE rolname = runtime_role
               AND (rolsuper OR rolcreaterole OR rolcreatedb OR rolreplication OR rolbypassrls)) THEN
        RAISE EXCEPTION 'Runtime role has administrative privileges';
    END IF;
    IF EXISTS (SELECT FROM pg_database WHERE datname = current_database()
               AND pg_has_role(runtime_role, datdba, 'MEMBER')) THEN
        RAISE EXCEPTION 'Runtime role must not own the database';
    END IF;

    -- Identity generators and indexes follow table ownership automatically.
    FOREACH object_name IN ARRAY ARRAY['duration', 'history', 'seat', 'seatlocation', 'users', 'incomplete_occupancy', 'sensor_health_history', 'sensor_checkpoint']::name[]
    LOOP
        IF to_regclass(format('public.%I', object_name)) IS NOT NULL THEN
            EXECUTE format('ALTER TABLE public.%I OWNER TO %I', object_name, migration_role);
            EXECUTE format('REVOKE ALL ON TABLE public.%I FROM %I', object_name, runtime_role);
            EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.%I TO %I',
                           object_name, runtime_role);
            EXECUTE format('GRANT USAGE ON SEQUENCE public.%I TO %I', object_name || '_id_seq', runtime_role);
        END IF;
    END LOOP;

    EXECUTE format('ALTER SCHEMA public OWNER TO %I', migration_role);
    EXECUTE format('CREATE SCHEMA IF NOT EXISTS smartseat_migrations AUTHORIZATION %I', migration_role);
    EXECUTE format('ALTER SCHEMA smartseat_migrations OWNER TO %I', migration_role);
    REVOKE ALL ON SCHEMA smartseat_migrations FROM PUBLIC;
    EXECUTE format('REVOKE ALL ON SCHEMA smartseat_migrations FROM %I', runtime_role);
    REVOKE CREATE ON SCHEMA public FROM PUBLIC;
    EXECUTE format('REVOKE ALL ON SCHEMA public FROM %I', runtime_role);
    EXECUTE format('GRANT USAGE ON SCHEMA public TO %I', runtime_role);
    EXECUTE format('ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA public
                    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO %I', migration_role, runtime_role);
    EXECUTE format('ALTER DEFAULT PRIVILEGES FOR ROLE %I IN SCHEMA public
                    GRANT USAGE ON SEQUENCES TO %I', migration_role, runtime_role);
    IF has_schema_privilege(runtime_role, 'smartseat_migrations', 'USAGE') OR
       has_schema_privilege(runtime_role, 'public', 'CREATE') OR
       has_database_privilege(runtime_role, current_database(), 'CREATE') THEN
        RAISE EXCEPTION 'Runtime role inherits database or application schema CREATE';
    END IF;
END
$$;

COMMIT;
