-- V5 (F3.1a): dataset templates (US-04, spec F3 §6). The datasets.domain rules are repeated here as the
-- last guard wherever SQL can express them. Keys and KPI codes are unique per template but checked at
-- commit (deferrable), so one save may swap two keys.

create table dataset_template (
    id         bigint generated always as identity primary key,
    name_en    text        not null check (length(name_en) between 1 and 120),
    name_ar    text        not null check (length(name_ar) between 1 and 120),
    locked     boolean     not null default false, -- true after the first upload (BR-11, spec F3 D-6)
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
-- D-8: names unique, any case, per language.
create unique index ux_dataset_template_name_en on dataset_template (lower(name_en));
create unique index ux_dataset_template_name_ar on dataset_template (lower(name_ar));

create table template_column (
    id          bigint generated always as identity primary key,
    template_id bigint  not null references dataset_template (id),
    position    int     not null check (position >= 0),
    column_key  text    not null check (column_key ~ '^[a-z][a-z0-9_]{0,39}$'), -- JSONB key of data_row (ADR-004)
    header_en   text    not null check (length(header_en) between 1 and 80),
    header_ar   text    not null check (length(header_ar) between 1 and 80),
    type        text    not null check (type in ('NUMBER', 'DATE', 'TEXT')),
    required    boolean not null,
    unit        text    check (unit is null or length(unit) between 1 and 20),
    min_value   numeric,
    max_value   numeric,
    constraint ck_template_column_min_max_number
        check ((min_value is null and max_value is null) or type = 'NUMBER'),
    constraint ck_template_column_min_le_max
        check (min_value is null or max_value is null or min_value <= max_value),
    constraint uq_template_column_key
        unique (template_id, column_key) deferrable initially deferred
);
create index ix_template_column_template on template_column (template_id);

-- BR-13 / spec F3 D-4: the sites expected to upload this template (and the only ones allowed to).
create table template_site (
    template_id bigint not null references dataset_template (id),
    site_id     bigint not null references site (id),
    primary key (template_id, site_id)
);
create index ix_template_site_site on template_site (site_id);

create table kpi_definition (
    id              bigint generated always as identity primary key,
    template_id     bigint not null references dataset_template (id),
    column_id       bigint not null references template_column (id) on delete restrict,
    code            text   not null check (code ~ '^[a-z][a-z0-9_]{0,39}$'),
    name_en         text   not null check (length(name_en) between 1 and 80),
    name_ar         text   not null check (length(name_ar) between 1 and 80),
    aggregation     text   not null
        check (aggregation in ('AVG', 'MIN', 'MAX', 'SUM', 'COUNT', 'PCT_OUTSIDE')),
    row_limit_op    text   check (row_limit_op in ('GT', 'GTE', 'LT', 'LTE')),
    row_limit_value numeric,
    unit            text   check (unit is null or length(unit) between 1 and 20),
    -- A row limit belongs to PCT_OUTSIDE, and PCT_OUTSIDE needs one (US-04).
    constraint ck_kpi_row_limit check (
        (aggregation = 'PCT_OUTSIDE') = (row_limit_op is not null and row_limit_value is not null)
        and (aggregation = 'PCT_OUTSIDE' or (row_limit_op is null and row_limit_value is null))),
    constraint uq_kpi_definition_code unique (template_id, code) deferrable initially deferred
);
create index ix_kpi_definition_template on kpi_definition (template_id);
create index ix_kpi_definition_column on kpi_definition (column_id);

-- F7 (US-13): at most one threshold per KPI; removed together with its KPI (spec F3 D-2).
create table kpi_threshold (
    kpi_id         bigint  primary key references kpi_definition (id) on delete cascade,
    direction      text    not null check (direction in ('ABOVE', 'BELOW')),
    warning_value  numeric not null,
    critical_value numeric not null
);
