-- V6 (F4.3a): uploads and their rows (US-06, US-08, spec F4 §6, ADR-004). The ingestion.domain rules are
-- repeated here wherever SQL can express them, as the last guard.

create table upload (
    id           bigint generated always as identity primary key,
    site_id      bigint      not null references site (id),
    template_id  bigint      not null references dataset_template (id),
    period_month date        not null check (extract(day from period_month) = 1), -- BR-07: a month, stored as its 1st
    version      int         not null check (version >= 1),
    status       text        not null check (status in ('ACTIVE', 'SUPERSEDED')),
    file_name    text        not null check (length(file_name) between 1 and 255),
    file_size    bigint      not null check (file_size between 1 and 10485760),      -- BR-02: 10 MB
    row_count    int         not null check (row_count between 1 and 50000),         -- BR-02: 50,000 rows
    uploaded_by  bigint      not null references app_user (id),
    uploaded_at  timestamptz not null default now(),
    constraint uq_upload_version unique (site_id, template_id, period_month, version)
);
-- BR-01: one active upload per site, template and month; older versions stay as history.
create unique index ux_upload_active on upload (site_id, template_id, period_month) where status = 'ACTIVE';
create index ix_upload_template_month on upload (template_id, period_month);
create index ix_upload_uploaded_at on upload (uploaded_at desc); -- F4.4 list, newest first

-- ADR-004: one JSONB object per data row, keyed by the template's column keys. Rows are written once and
-- never updated (BR-01: superseded versions are read-only).
create table data_row (
    upload_id  bigint not null references upload (id),
    row_no     int    not null check (row_no >= 2), -- the file's row number; row 1 is at least the header
    row_values jsonb  not null check (jsonb_typeof(row_values) = 'object'),
    primary key (upload_id, row_no)
);