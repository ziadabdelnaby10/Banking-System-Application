-- N12: every template create/edit keeps the full content so changes can be reviewed and rolled back by hand.
create table notification_template_history (
    id bigint generated always as identity primary key,
    template_code varchar(120) not null,
    template_version bigint not null,
    changed_by uuid not null,
    changed_at timestamptz not null,
    subject_template varchar(512),
    body_template text not null,
    description varchar(1000),
    sensitive boolean not null
);

create index notification_template_history_code_idx on notification_template_history (template_code, id desc);
