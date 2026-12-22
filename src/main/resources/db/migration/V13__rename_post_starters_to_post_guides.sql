alter table post_starters rename to post_guides;
alter table post_guides rename constraint post_starters_pkey to post_guides_pkey;
alter table post_guides rename constraint post_starters_post_id_fkey to post_guides_post_id_fkey;
