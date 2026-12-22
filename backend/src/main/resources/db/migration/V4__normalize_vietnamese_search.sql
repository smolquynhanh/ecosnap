-- C locale folds ASCII only. Remove accents before applying lower().
CREATE OR REPLACE FUNCTION immutable_unaccent_lower(input TEXT)
RETURNS TEXT LANGUAGE sql IMMUTABLE PARALLEL SAFE
AS $$
  SELECT LOWER(TRANSLATE(unaccent(COALESCE(input, '')), 'đĐ', 'dD'));
$$;

REINDEX INDEX idx_users_fullname_trgm;
REINDEX INDEX idx_items_search_trgm;
REINDEX INDEX idx_cp_search_trgm;
