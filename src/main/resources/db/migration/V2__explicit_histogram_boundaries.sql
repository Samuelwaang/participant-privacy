-- Old histograms retain NULL and are interpreted using their saved equal-width bins.
ALTER TABLE population_histogram ADD COLUMN IF NOT EXISTS bin_boundaries VARCHAR(4000);
