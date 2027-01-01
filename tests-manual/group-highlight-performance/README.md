# Groups panel highlighting performance

This benchmark measures how long JavaFX takes to process selection changes and entry edits, including queued group highlight refreshes.

1. From the repository root, generate a 100,000-entry fixture if `generated-large-library.bib` does not already exist.

   ```sh
   python3 scripts/bib-file-generator_groups_latexauthors.py
   ```

2. Opt in to the benchmark.

   ```sh
   ./gradlew :jabgui:test -PgroupHighlightPerformance --tests '*GroupHighlightPerformanceTest' --rerun
   ```

3. Open `jabgui/build/group-highlight-performance.csv`. The benchmark records 35 measured trials per workload after 15 warmup trials. Check that `matched` is `true` for all `assign-100-selected` trials.

To compare revisions, save the CSV after each run and use the same test, fixture, machine, and JDK. Compare the median and 95th percentile of `wall_ms` per workload. The `edit-one-unselected-512-groups` workload measures the cost of editing one unrelated entry with 25,000 other entries selected.
