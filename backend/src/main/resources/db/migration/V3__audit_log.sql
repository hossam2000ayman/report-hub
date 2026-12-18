-- V3 (F1.3a): audit log (BR-09). Who did what, when; written in the same transaction as the change.
-- Rows are never updated or deleted by the application.

create table audit_log (
    id          bigint generated always as identity primary key,
    at          timestamptz not null default now(),
    actor_id    bigint      references app_user (id), -- null = the system (e.g. first-admin bootstrap)
    action      text        not null check (action ~ '^[A-Z][A-Z_]{2,49}$'), -- e.g. USER_CREATED
    entity_type text        not null check (length(entity_type) between 1 and 50),
    entity_id   bigint,
    details     jsonb       not null default '{}' -- never passwords, hashes or file contents
);

create index ix_audit_log_entity on audit_log (entity_type, entity_id);
create index ix_audit_log_at on audit_log (at desc);
create index ix_audit_log_actor on audit_log (actor_id); -- FK lookups and "what did this user do"
