-- Existing releases retain BOTH and their original values, signatures and costs.
ALTER TABLE measurement_revision ADD COLUMN statistics VARCHAR(16) NOT NULL DEFAULT 'BOTH' CHECK (statistics IN ('MEAN','PERCENTILE','BOTH'));
ALTER TABLE demo_population_summary ADD COLUMN statistics VARCHAR(16) NOT NULL DEFAULT 'BOTH' CHECK (statistics IN ('MEAN','PERCENTILE','BOTH'));
ALTER TABLE demo_population_summary ALTER COLUMN protected_mean DROP NOT NULL;
ALTER TABLE demo_population_summary ADD COLUMN configured_boundaries VARCHAR(4000);
ALTER TABLE demo_population_summary ADD COLUMN configured_histogram_epsilon DOUBLE PRECISION;
