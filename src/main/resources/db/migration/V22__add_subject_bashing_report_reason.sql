alter table reports drop constraint ck_reports_reason;

alter table reports add constraint ck_reports_reason check (
    reason in ('SPAM', 'ABUSE', 'SUBJECT_BASHING', 'SEXUAL', 'ILLEGAL', 'PERSONAL_INFO', 'OTHER')
);
