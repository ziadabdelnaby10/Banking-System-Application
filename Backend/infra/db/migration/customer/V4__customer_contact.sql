-- K3: contact details. Email is required for every new customer (the only notification channel), but rows that
-- existed before this migration have none, so the column stays nullable. Unique case-insensitively among set values.
alter table customers add column email varchar(254);
alter table customers add column phone varchar(20);

create unique index customers_email_uk on customers (lower(email)) where email is not null;
