-- Apply to the location database as its owner. Only verified public places belong here.
CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- A deterministic trigram vector for spelling variations. The user confirms the result.
CREATE OR REPLACE FUNCTION address_features(input text) RETURNS vector(256)
LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS $$
  WITH buckets AS (
    SELECT (hashtextextended(trigram, 0) & 255)::integer AS bucket, count(*) AS weight
    FROM unnest(show_trgm(lower(trim(input)))) AS trigram GROUP BY 1
  )
  SELECT array_agg(coalesce(weight, 0)::real ORDER BY i)::vector(256)
  FROM generate_series(0,255) AS i LEFT JOIN buckets ON bucket=i
$$;

CREATE TABLE IF NOT EXISTS verified_places (
  id integer GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  display_address varchar(255) NOT NULL UNIQUE CHECK (length(trim(display_address)) >= 3),
  point geography(Point,4326) NOT NULL,
  search_vector vector(256) GENERATED ALWAYS AS (address_features(display_address)) STORED
);
CREATE INDEX IF NOT EXISTS verified_places_search_idx ON verified_places USING hnsw (search_vector vector_cosine_ops);
CREATE INDEX IF NOT EXISTS verified_places_point_idx ON verified_places USING gist (point);
