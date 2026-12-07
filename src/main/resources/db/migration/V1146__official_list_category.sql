-- Official list categories (fork, V1146; user approved 2026-12-06): /lists/official is split into tabs (Best of all
-- time, Genres & themes, People, Series in order, TV). The category belongs to the official marking, so it lives on
-- official_lists and goes away when a list is un-marked. NULL = not picked: the app derives it from the list's name
-- (OfficialCategoryRule), so a newly marked list lands in a sensible tab without anyone choosing one.
ALTER TABLE official_lists ADD COLUMN category VARCHAR(16)
  CONSTRAINT official_lists_category_check CHECK (category IN ('best', 'genres', 'people', 'series', 'tv'));
