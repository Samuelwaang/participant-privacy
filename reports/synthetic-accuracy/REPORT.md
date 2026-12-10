# Synthetic accuracy experiment

Generated entirely from invented data. No database was accessed and no release budget was spent. This report evaluates utility; it does not prove differential privacy or approve an epsilon.

## Method

Seed: 20261116. Bounds: 0–100. 300 independent noise trials per scenario; 144 scenarios. Each scenario uses one fixed synthetic population, so uncertainty here is conditional on that population. Mean and histogram each use the listed epsilon; a corresponding application release would cost twice that value. Production algorithms are called through their test-only noise seam; deterministic randomness exists only in test code.

Distributions: uniform on 0–100; Gaussian clustered around 50 (SD 7, clipped); skewed 100×U³; tied values sampled from {0,25,50,75,100}. Layouts: 5, 10 or 20 equal bins, plus unequal boundaries [0,10,30,70,90,100].

Percentile reference: empirical midrank = 100×(count below + half count equal)/n, evaluated at every participant score. This explicit convention is a comparison target, not a claim that the application implements exact midrank. Interpolation assumes uniform density within each bin and maps endpoints to 0/100; ties and boundary masses can therefore have substantial error even without noise.

MAE is average absolute error. Mean errors are score points; percentile errors are percentage points. Binning-only error uses an exact-count histogram; protected error compares the noisy histogram to empirical midrank. Noise-change error compares noisy and exact-count interpolations: these absolute errors are not additive. P95 is the nearest-rank 95th percentile of absolute errors, not a confidence interval. Tail MAE includes reference positions ≤10 or ≥90. Unavailable counts whole histogram trials with zero noisy mass; these are excluded from percentile-error averages. NaN denotes no eligible observations.

## Default-like layout: ten equal bins, epsilon 1 per statistic

| Distribution | n | Mean MAE | Mean P95 | Binning-only percentile MAE | Protected percentile MAE | Protected percentile P95 | Unavailable / 300 |
|---|---:|---:|---:|---:|---:|---:|---:|
| uniform | 100 | 0.956 | 2.742 | 0.92 | 2.60 | 7.46 | 0 |
| uniform | 500 | 0.205 | 0.587 | 0.48 | 0.71 | 1.85 | 0 |
| uniform | 1000 | 0.108 | 0.328 | 0.29 | 0.40 | 0.99 | 0 |
| clustered | 100 | 0.906 | 2.681 | 5.35 | 6.67 | 13.80 | 0 |
| clustered | 500 | 0.195 | 0.614 | 3.14 | 3.39 | 6.10 | 0 |
| clustered | 1000 | 0.102 | 0.292 | 3.22 | 3.32 | 6.77 | 0 |
| skewed | 100 | 0.882 | 2.613 | 6.50 | 7.86 | 20.74 | 0 |
| skewed | 500 | 0.180 | 0.573 | 5.74 | 5.98 | 18.97 | 0 |
| skewed | 1000 | 0.105 | 0.310 | 4.83 | 4.93 | 16.34 | 0 |
| tied | 100 | 0.992 | 2.888 | 7.63 | 8.16 | 14.03 | 0 |
| tied | 500 | 0.198 | 0.533 | 6.47 | 6.60 | 11.10 | 0 |
| tied | 1000 | 0.095 | 0.259 | 5.73 | 5.81 | 10.20 | 0 |

## Bin choice at n=1000, epsilon 1 per statistic

| Distribution | Bins | Binning-only percentile MAE | Protected percentile MAE |
|---|---|---:|---:|
| uniform | equal-5 | 0.46 | 0.50 |
| uniform | equal-10 | 0.29 | 0.40 |
| uniform | equal-20 | 0.19 | 0.42 |
| uniform | unequal-5 | 0.41 | 0.45 |
| clustered | equal-5 | 3.54 | 3.58 |
| clustered | equal-10 | 3.22 | 3.32 |
| clustered | equal-20 | 0.85 | 1.16 |
| clustered | unequal-5 | 11.33 | 11.36 |
| skewed | equal-5 | 7.77 | 7.80 |
| skewed | equal-10 | 4.83 | 4.93 |
| skewed | equal-20 | 3.22 | 3.41 |
| skewed | unequal-5 | 5.28 | 5.30 |
| tied | equal-5 | 6.14 | 6.18 |
| tied | equal-10 | 5.73 | 5.81 |
| tied | equal-20 | 10.02 | 9.91 |
| tied | unequal-5 | 6.14 | 6.19 |

## How to use the results

Compare populations, epsilon allocations and bin layouts in results.csv. More participants reduce mean noise at fixed bounds/epsilon. Binning error may dominate percentile error for concentrated or tied scores; more bins are not automatically better after noise. For an unclamped ideal Laplace mean, the theoretical 95% absolute-noise threshold is ln(20)×100/(n×epsilon); empirical P95 will vary with the finite trial count. Do not select and publish the best-looking random trial. These synthetic results do not establish accuracy on actual study data, account for sampling error, or validate a production privacy guarantee.
