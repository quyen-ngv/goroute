-- What the place search index still has to read. Before this the index found out by hashing every
-- place every five minutes, which kept the disk reading all day. SQL imports write places without
-- going through the application and with a fixed updated_at, so only the tables themselves can
-- tell; hence triggers. Read and emptied by PlaceSearchIndexServiceImpl#syncWithDatabase.
--
-- Append-only and without a unique place_id on purpose: an upsert would make two transactions
-- that write the same places wait for, or deadlock with, each other.
CREATE TABLE IF NOT EXISTS place_search_changes (
    id       BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    place_id UUID NOT NULL
);

CREATE OR REPLACE FUNCTION goroute_place_search_changed() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        INSERT INTO public.place_search_changes (place_id) VALUES (OLD.id);
    ELSE
        INSERT INTO public.place_search_changes (place_id) VALUES (NEW.id);
    END IF;
    RETURN NULL;
END;
$$;

-- For the tables that hang off a place: translations and food tags.
CREATE OR REPLACE FUNCTION goroute_place_child_search_changed() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        INSERT INTO public.place_search_changes (place_id) VALUES (OLD.place_id);
    ELSE
        INSERT INTO public.place_search_changes (place_id) VALUES (NEW.place_id);
    END IF;
    RETURN NULL;
END;
$$;

DROP TRIGGER IF EXISTS trg_place_search_added_removed ON places;
CREATE TRIGGER trg_place_search_added_removed
    AFTER INSERT OR DELETE ON places
    FOR EACH ROW EXECUTE FUNCTION goroute_place_search_changed();

-- The columns the index stores, not the scores: a rescore indexes its places itself.
DROP TRIGGER IF EXISTS trg_place_search_updated ON places;
CREATE TRIGGER trg_place_search_updated
    AFTER UPDATE OF visibility_status, title, search_aliases, address, ward_code, province_code, category, sub_types, latitude, longitude, place_group, destinations, status ON places
    FOR EACH ROW
    WHEN (OLD.visibility_status IS DISTINCT FROM NEW.visibility_status
       OR OLD.title IS DISTINCT FROM NEW.title
       OR OLD.search_aliases IS DISTINCT FROM NEW.search_aliases
       OR OLD.address IS DISTINCT FROM NEW.address
       OR OLD.ward_code IS DISTINCT FROM NEW.ward_code
       OR OLD.province_code IS DISTINCT FROM NEW.province_code
       OR OLD.category IS DISTINCT FROM NEW.category
       OR OLD.sub_types IS DISTINCT FROM NEW.sub_types
       OR OLD.latitude IS DISTINCT FROM NEW.latitude
       OR OLD.longitude IS DISTINCT FROM NEW.longitude
       OR OLD.place_group IS DISTINCT FROM NEW.place_group
       OR OLD.destinations IS DISTINCT FROM NEW.destinations
       OR OLD.status IS DISTINCT FROM NEW.status)
    EXECUTE FUNCTION goroute_place_search_changed();

DROP TRIGGER IF EXISTS trg_place_translation_search_added_removed ON place_translations;
CREATE TRIGGER trg_place_translation_search_added_removed
    AFTER INSERT OR DELETE ON place_translations
    FOR EACH ROW EXECUTE FUNCTION goroute_place_child_search_changed();

DROP TRIGGER IF EXISTS trg_place_translation_search_updated ON place_translations;
CREATE TRIGGER trg_place_translation_search_updated
    AFTER UPDATE OF name, locale ON place_translations
    FOR EACH ROW
    WHEN (OLD.name IS DISTINCT FROM NEW.name OR OLD.locale IS DISTINCT FROM NEW.locale)
    EXECUTE FUNCTION goroute_place_child_search_changed();

DROP TRIGGER IF EXISTS trg_place_food_search_changed ON place_foods;
CREATE TRIGGER trg_place_food_search_changed
    AFTER INSERT OR DELETE ON place_foods
    FOR EACH ROW EXECUTE FUNCTION goroute_place_child_search_changed();
