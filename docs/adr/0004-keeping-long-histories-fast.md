# ADR 0004: Keeping Long Histories Fast

- **Status:** Accepted
- **Date:** 2026-12-23

## Context
All screens read one `MainUiState`, which holds every record of the selected vehicle. With 10,000 records, changing a setting read them all again, and Home, Logs and Analytics worked out their totals again on the main thread. A GPS trip read all its points on every step of its slider.

## Decision
1. **Records are loaded per vehicle.** `MainViewModel` reloads them only when another vehicle is selected. Settings, vehicles and categories are combined with the records already read, on a background dispatcher. A state never mixes one vehicle with another's records.
2. **Unchanged lists keep their identity.** Room queries pass through `distinctUntilChanged`, so `remember(state.fuels)` and similar only run again when the records differ. Totals in screens must be remembered with the lists they use as keys.
3. **Format only what is shown.** Lists sort plain records and format visible rows. Chart tables and the report preview show a page at a time, with "Load more". Shared files are always complete. Charts draw the lowest and highest value per two pixels, because the system paints every point again while a page scrolls.
4. **Files to share are written off the main thread.**
5. **Consumption intervals are rewritten from the first difference onward.** Screens read them in the order they were written, so later rows are replaced too instead of updating single rows in place.
6. **Decrypted credentials stay in memory** until they change or the app closes. Capability checks on screens ask for them often, and each read used the Android Keystore. The file on disk stays encrypted as in ADR 0002.

## Consequences
- Adding a list to `MainUiState` needs `distinctUntilChanged` on its flow, and a `remember` around anything worked out from it.
- `PerformanceBehaviorTest`, `HomeSummaryTest` and `ChartAxisTest` compare the shortcuts with the full calculation.
