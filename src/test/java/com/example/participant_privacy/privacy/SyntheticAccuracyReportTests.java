package com.example.participant_privacy.privacy;

import java.nio.file.*;
import java.util.*;
import java.util.function.DoubleUnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

/** Offline synthetic experiment. No Spring context, JDBC, source files, accounts or release ledger. */
class SyntheticAccuracyReportTests {
    static final long SEED=20261116L;
    static final int TRIALS=300;
    record Row(String distribution,int n,double epsilon,String bins,int binCount,double meanScale,
               double meanMae,double meanP95,double binningMae,double privatePercentileMae,
               double privatePercentileP95,double noiseOnlyMae,double tailMae,int unavailable,int queries) {
        String csv() {
            return String.format(Locale.ROOT,"%s,%d,%.2f,%s,%d,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%.6f,%d,%d",
                    distribution,n,epsilon,bins,binCount,meanScale,meanMae,meanP95,binningMae,privatePercentileMae,
                    privatePercentileP95,noiseOnlyMae,tailMae,unavailable,queries);
        }
    }
    static double average(List<Double> values) { return values.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN); }
    static double p95(List<Double> values) {
        if(values.isEmpty()) return Double.NaN;
        var sorted=values.stream().sorted().toList();return sorted.get((int)Math.ceil(sorted.size()*0.95)-1);
    }
    static double midrank(List<Double> values,double x) {
        long below=values.stream().filter(v->v<x).count(),equal=values.stream().filter(v->v==x).count();
        return 100.0*(below+0.5*equal)/values.size();
    }
    static List<Double> population(String shape,int n) {
        var random=new Random(SEED+shape.hashCode()+n);var scores=new ArrayList<Double>();
        for(int i=0;i<n;i++) {
            double value=switch(shape) {
                case "uniform" -> random.nextDouble()*100;
                case "clustered" -> Math.max(0,Math.min(100,50+random.nextGaussian()*7));
                case "skewed" -> Math.pow(random.nextDouble(),3)*100;
                case "tied" -> List.of(0.0,25.0,50.0,75.0,100.0).get(random.nextInt(5));
                default -> throw new IllegalArgumentException(shape);
            };
            scores.add(value);
        }
        return scores;
    }
    static DoubleUnaryOperator noise(Random random) {
        // Repeatable TEST-ONLY inverse CDF. Production continues to use SecureRandom.
        return scale -> {
            double u;do {u=random.nextDouble()-0.5;} while(u==-0.5);
            return -scale*Math.signum(u)*Math.log1p(-2*Math.abs(u));
        };
    }
    static Row experiment(String shape,int n,double epsilon,String name,List<Double> edges) {
        var values=population(shape,n);
        var exact=new DifferentialPrivacy(scale->0);
        double mean=exact.privateMean(values,0,100,epsilon);
        var plain=exact.privateHistogram(values,edges,epsilon);
        // Evaluate the scores participants actually have; fixed throughout this scenario.
        var truePositions=values.stream().map(x->midrank(values,x)).toList();
        var plainPositions=values.stream().map(plain::percentile).toList();
        var binErrors=new ArrayList<Double>();
        for(int i=0;i<n;i++) binErrors.add(Math.abs(plainPositions.get(i)-truePositions.get(i)));
        var meanErrors=new ArrayList<Double>();var percentileErrors=new ArrayList<Double>();
        var noiseErrors=new ArrayList<Double>();var tailErrors=new ArrayList<Double>();
        var privateMath=new DifferentialPrivacy(noise(new Random(SEED+31L*shape.hashCode()+n+name.hashCode()+Double.doubleToLongBits(epsilon))));
        int unavailable=0;
        for(int t=0;t<TRIALS;t++) {
            meanErrors.add(Math.abs(privateMath.privateMean(values,0,100,epsilon)-mean));
            var histogram=privateMath.privateHistogram(values,edges,epsilon);
            if(histogram.percentile(50)==null) {unavailable++;continue;}
            for(int i=0;i<n;i++) {
                double estimated=histogram.percentile(values.get(i));
                double error=Math.abs(estimated-truePositions.get(i));
                percentileErrors.add(error);noiseErrors.add(Math.abs(estimated-plainPositions.get(i)));
                if(truePositions.get(i)<=10 || truePositions.get(i)>=90) tailErrors.add(error);
            }
        }
        return new Row(shape,n,epsilon,name,edges.size()-1,100.0/n/epsilon,average(meanErrors),p95(meanErrors),
                average(binErrors),average(percentileErrors),p95(percentileErrors),average(noiseErrors),average(tailErrors),unavailable,percentileErrors.size());
    }
    @Test void referenceMetricsHaveExplicitTieConvention() {
        assertEquals(50,midrank(List.of(20.0,50.0,50.0,80.0),50));
        assertEquals(0,midrank(List.of(20.0,50.0),0));assertEquals(100,midrank(List.of(20.0,50.0),100));
        assertEquals(3,p95(List.of(1.0,2.0,3.0)));
        var a=noise(new Random(SEED));var b=noise(new Random(SEED));
        assertEquals(a.applyAsDouble(2),b.applyAsDouble(2));
    }
    @Test @EnabledIfSystemProperty(named="accuracy.report",matches="true")
    void generateReport() throws Exception {
        var layouts=new LinkedHashMap<String,List<Double>>();
        for(int bins:List.of(5,10,20)) layouts.put("equal-"+bins,ProtectedHistogram.equalBoundaries(0,100,bins));
        layouts.put("unequal-5",List.of(0.0,10.0,30.0,70.0,90.0,100.0));
        var rows=new ArrayList<Row>();
        for(String shape:List.of("uniform","clustered","skewed","tied"))
            for(int n:List.of(100,500,1000)) for(double epsilon:List.of(0.25,0.5,1.0))
                for(var layout:layouts.entrySet()) rows.add(experiment(shape,n,epsilon,layout.getKey(),layout.getValue()));
        var folder=Path.of("reports","synthetic-accuracy");Files.createDirectories(folder);
        var csv=new StringBuilder("distribution,n,epsilon_per_statistic,bins,bin_count,mean_scale,mean_mae,mean_abs_error_p95,binning_only_percentile_mae,private_percentile_mae,private_percentile_abs_error_p95,noise_change_percentile_mae,tail_percentile_mae,unavailable_histograms,available_participant_queries\n");
        rows.forEach(row->csv.append(row.csv()).append('\n'));
        Files.writeString(folder.resolve("results.csv"),csv);
        var report=new StringBuilder("# Synthetic accuracy experiment\n\nGenerated entirely from invented data. No database was accessed and no release budget was spent. This report evaluates utility; it does not prove differential privacy or approve an epsilon.\n\n");
        report.append("## Method\n\nSeed: ").append(SEED).append(". Bounds: 0–100. ").append(TRIALS).append(" independent noise trials per scenario; ").append(rows.size()).append(" scenarios. Each scenario uses one fixed synthetic population, so uncertainty here is conditional on that population. Mean and histogram each use the listed epsilon; a corresponding application release would cost twice that value. Production algorithms are called through their test-only noise seam; deterministic randomness exists only in test code.\n\n");
        report.append("Distributions: uniform on 0–100; Gaussian clustered around 50 (SD 7, clipped); skewed 100×U³; tied values sampled from {0,25,50,75,100}. Layouts: 5, 10 or 20 equal bins, plus unequal boundaries [0,10,30,70,90,100].\n\n");
        report.append("Percentile reference: empirical midrank = 100×(count below + half count equal)/n, evaluated at every participant score. This explicit convention is a comparison target, not a claim that the application implements exact midrank. Interpolation assumes uniform density within each bin and maps endpoints to 0/100; ties and boundary masses can therefore have substantial error even without noise.\n\n");
        report.append("MAE is average absolute error. Mean errors are score points; percentile errors are percentage points. Binning-only error uses an exact-count histogram; protected error compares the noisy histogram to empirical midrank. Noise-change error compares noisy and exact-count interpolations: these absolute errors are not additive. P95 is the nearest-rank 95th percentile of absolute errors, not a confidence interval. Tail MAE includes reference positions ≤10 or ≥90. Unavailable counts whole histogram trials with zero noisy mass; these are excluded from percentile-error averages. NaN denotes no eligible observations.\n\n");
        report.append("## Default-like layout: ten equal bins, epsilon 1 per statistic\n\n| Distribution | n | Mean MAE | Mean P95 | Binning-only percentile MAE | Protected percentile MAE | Protected percentile P95 | Unavailable / 300 |\n|---|---:|---:|---:|---:|---:|---:|---:|\n");
        for(var row:rows) if(row.epsilon==1 && row.bins.equals("equal-10")) report.append(String.format(Locale.ROOT,"| %s | %d | %.3f | %.3f | %.2f | %.2f | %.2f | %d |%n",row.distribution,row.n,row.meanMae,row.meanP95,row.binningMae,row.privatePercentileMae,row.privatePercentileP95,row.unavailable));
        report.append("\n## Bin choice at n=1000, epsilon 1 per statistic\n\n| Distribution | Bins | Binning-only percentile MAE | Protected percentile MAE |\n|---|---|---:|---:|\n");
        for(var row:rows) if(row.n==1000 && row.epsilon==1) report.append(String.format(Locale.ROOT,"| %s | %s | %.2f | %.2f |%n",row.distribution,row.bins,row.binningMae,row.privatePercentileMae));
        report.append("\n## How to use the results\n\nCompare populations, epsilon allocations and bin layouts in results.csv. More participants reduce mean noise at fixed bounds/epsilon. Binning error may dominate percentile error for concentrated or tied scores; more bins are not automatically better after noise. For an unclamped ideal Laplace mean, the theoretical 95% absolute-noise threshold is ln(20)×100/(n×epsilon); empirical P95 will vary with the finite trial count. Do not select and publish the best-looking random trial. These synthetic results do not establish accuracy on actual study data, account for sampling error, or validate a production privacy guarantee.\n");
        Files.writeString(folder.resolve("REPORT.md"),report);
        assertEquals(144,rows.size());assertTrue(rows.stream().allMatch(r->Double.isFinite(r.meanMae)&&r.meanMae>=0));
        System.out.println("Synthetic report written to "+folder.toAbsolutePath());
    }
}
