-- V4 (F2.1, spec F2 D-2): the database keeps the last guard on site and company fields, so data written
-- outside the application (SQL, a future bug) still follows the rules. Same rules as sites.domain.

alter table site
    add constraint ck_site_code_upper check (code = upper(code)),
    add constraint ck_site_code_format check (code ~ '^[A-Z0-9-]{2,20}$'),
    add constraint ck_site_name_en_length check (length(name_en) between 1 and 120),
    add constraint ck_site_name_ar_length check (length(name_ar) between 1 and 120),
    add constraint ck_site_city_length check (city is null or length(city) between 1 and 80);

alter table company_settings
    add constraint ck_company_name_en_length check (length(name_en) between 1 and 120),
    add constraint ck_company_name_ar_length check (length(name_ar) between 1 and 120);
