-- V1 (F1.1a): company settings, users, sites and which sites each user may see.
-- Rules in the database: docs/data-model.md. Ids: bigint identity. Times: timestamptz (UTC).

-- Exactly one row (id = 1) holds the company's names, logo and time zone (US-17, filled in F2.2).
create table company_settings (
    id                smallint primary key default 1 check (id = 1),
    name_en           text     not null default 'My company',
    name_ar           text     not null default 'شركتي',
    logo              bytea,
    logo_content_type text check (logo_content_type in ('image/png', 'image/jpeg')),
    timezone          text     not null default 'Africa/Cairo'
);
insert into company_settings (id) values (1);

create table app_user (
    id                   bigint generated always as identity primary key,
    email                text        not null unique check (email = lower(email)),
    password_hash        text        not null,
    display_name         text        not null check (length(display_name) between 1 and 100),
    role                 text        not null check (role in ('ADMIN', 'UPLOADER', 'VIEWER')),
    active               boolean     not null default true,
    must_change_password boolean     not null default true,
    created_at           timestamptz not null default now()
);

create table site (
    id      bigint generated always as identity primary key,
    code    text    not null unique,
    name_en text    not null,
    name_ar text    not null,
    city    text,
    active  boolean not null default true
);

-- BR-05: which sites an UPLOADER or VIEWER may see (ADMIN has no rows: sees all).
create table user_site (
    user_id bigint not null references app_user (id),
    site_id bigint not null references site (id),
    primary key (user_id, site_id)
);
create index ix_user_site_site on user_site (site_id);
