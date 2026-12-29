create index idx_post_thanks_user_id_created_at_post_id on post_thanks (user_id, created_at, post_id);
drop index idx_post_thanks_user_id;
