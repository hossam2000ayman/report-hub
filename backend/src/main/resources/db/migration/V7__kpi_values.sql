-- V7 (F4.3a): KPI values of the active uploads (BR-04, BR-06, spec F4 §6). An alert is a kpi_value with a
-- severity other than OK (data model decision 1). part_a / part_b roll up exactly across sites and months
-- (spec F5 D-1): AVG = sum / count, PCT_OUTSIDE = outside / valued, SUM, COUNT, MIN, MAX = value / null.

create table kpi_value (
    id           bigint generated always as identity primary key,
    upload_id    bigint  not null references upload (id),
    kpi_id       bigint  not null references kpi_definition (id) on delete cascade, -- spec F3 D-2
    site_id      bigint  not null references site (id),
    period_month date    not null check (extract(day from period_month) = 1),
    value        numeric not null,
    part_a       numeric not null,
    part_b       numeric check (part_b is null or part_b > 0),
    severity     text    not null check (severity in ('OK', 'WARNING', 'CRITICAL')),
    constraint uq_kpi_value unique (kpi_id, site_id, period_month) -- BR-04: only the active upload's values
);
create index ix_kpi_value_kpi_month on kpi_value (kpi_id, period_month);
create index ix_kpi_value_upload on kpi_value (upload_id);
create index ix_kpi_value_alerts on kpi_value (period_month) where severity <> 'OK';