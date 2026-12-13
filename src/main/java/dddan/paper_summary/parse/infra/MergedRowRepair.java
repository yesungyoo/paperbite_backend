package dddan.paper_summary.parse.infra;

import java.util.*;
import java.util.regex.Pattern;

/** Expands a centered first-column label across exactly two adjacent data rows. */
final class MergedRowRepair {
    private MergedRowRepair() {}
    private static final Pattern NUMBER = Pattern.compile("[+-]?\\d+(?:\\.\\d+)?%?");
    record Result(List<List<String>> rows, int repairedLabels) {}

    static Result repair(List<List<String>> input, List<Double> centers) {
        if (input.size() != centers.size() || input.size() < 4)
            return new Result(input, 0);
        int width = input.getFirst().size();
        if (width < 3 || input.stream().anyMatch(r -> r.size() != width))
            return new Result(input, 0);
        // Every row needs a measured, strictly increasing vertical center.
        for (int i=0; i<centers.size(); i++) {
            if (!Double.isFinite(centers.get(i)) || (i>0 && centers.get(i)<=centers.get(i-1)))
                return new Result(input, 0);
        }
        List<List<String>> rows = new ArrayList<>();
        input.forEach(r -> rows.add(new ArrayList<>(r)));
        Set<Integer> removed = new HashSet<>();
        Set<Integer> assigned = new HashSet<>();
        for (int i=2; i+1<input.size(); i++) {
            var label=input.get(i); var above=input.get(i-1); var below=input.get(i+1);
            if (label.getFirst().isBlank() || !label.getFirst().matches(".*\\p{L}.*")
                    || label.subList(1,width).stream().anyMatch(s -> !s.isBlank())
                    || !above.getFirst().isBlank() || !below.getFirst().isBlank()) continue;
            // Match numeric columns, requiring at least two trailing numeric values.
            int numeric=0;
            boolean compatible=true;
            for (int c=1;c<width;c++) {
                String a=above.get(c).strip(), b=below.get(c).strip();
                boolean na=NUMBER.matcher(a).matches(), nb=NUMBER.matcher(b).matches();
                if (na!=nb || a.isBlank()!=b.isBlank()) compatible=false;
                if (na && nb) numeric++;
            }
            if (!compatible || numeric<2 || !NUMBER.matcher(above.getLast().strip()).matches()) continue;
            double up=centers.get(i)-centers.get(i-1), down=centers.get(i+1)-centers.get(i);
            if (up<1 || down<1 || up+down>24 || Math.abs(up-down)>0.25*(up+down)) continue;
            // Do not assign a data row to two competing labels. Abort on ambiguity.
            if (assigned.contains(i-1) || assigned.contains(i+1)) return new Result(input,0);
            assigned.add(i-1); assigned.add(i+1);
            rows.get(i-1).set(0,label.getFirst());
            rows.get(i+1).set(0,label.getFirst());
            removed.add(i);
        }
        if (removed.isEmpty()) return new Result(input,0);
        List<List<String>> out=new ArrayList<>();
        for(int i=0;i<rows.size();i++) if(!removed.contains(i)) out.add(List.copyOf(rows.get(i)));
        return new Result(List.copyOf(out),removed.size());
    }
}
