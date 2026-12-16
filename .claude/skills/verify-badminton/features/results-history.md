# Results and history

The 结果 tab lists tonight's booked sessions with time, court, account name, and order number, and offers cancellation/refund confirmation. The 历史 tab summarises last week's booked session count by account and by weekday. On a fresh install both tabs have explicit empty states; order and history data require real school bookings and a synced account.

## Sub-features

- `results-empty` opens the 结果 tab on a fresh install and shows `暂无记录`.
- `history-empty` opens the 历史 tab on a fresh install and shows `上周抢到 0 场` with the seven weekday rows marked `没抢到`.
- `results-list-cancel` shows real booked order cards and the cancel/refund confirmation dialog (`申请退订？` for paid orders or `取消这一场？` for unpaid ones) after real orders exist.
- `history-populated` shows per-account bars and per-day counts for last week after real order history is synced.

## How to get to it (user POV)

- Tap the bottom tab `结果` or the home result card (`查看今晚结果`) to see tonight's orders.
- Tap the bottom tab `历史` to see last week's summary.
- On 结果 with real orders, tap the cancel control on an order card. Its accessibility description is `取消 <时间标签> 这一场`, where the time label is a range like `18:00-20:00` (copy it from the order row or `visible` output), e.g. `tap --desc "取消 18:00-20:00 这一场"`; this opens the confirmation dialog with `再想想` and `申请退订`/`取消这场` as shown (`申请退订` for paid, `取消这场` for unpaid).
- Use the bottom tabs `值守` / `账号` / `结果` / `历史` to move between the four main areas.

## Driving it with control-badminton

Preconditions:

- Fresh `control-badminton launch` + `doctor: OK`; no orders exist in the local database and no account has been synced.
- The app is on the 值守 home screen.

- **Results empty state.** Tap the 结果 tab and confirm the empty card. Run `control-badminton tap --desc "结果"`, `control-badminton wait --text "暂无记录"`, `control-badminton save-ui --name results-history/01-results-empty.xml`, and `control-badminton screenshot --name results-history/01-results-empty.png`. The hierarchy shows the `结果` title, the selected bottom tab `结果`, and `暂无记录`.
- **History empty state.** Tap the 历史 tab and confirm the zero summary and weekday rows. Run `control-badminton tap --desc "历史"`, `control-badminton wait --text "上周抢到 0 场"`, `control-badminton wait --text "每天"`, `control-badminton wait --text "没抢到"`, `control-badminton save-ui --name results-history/02-history-empty.xml`, and `control-badminton screenshot --name results-history/02-history-empty.png`. The hierarchy shows `周日`…`周一` rows, each `没抢到`, and the selected bottom tab `历史`.
- **Return to duty.** Run `control-badminton tap --desc "值守"` and `control-badminton wait --text "今晚值守"`.
- **Cancel/refund flow (requires real order).** With a real booked order visible on 结果, run `control-badminton visible` and copy the order row's full time range label (for example `18:00-20:00`, not a single `HH:MM`), then run `control-badminton tap --desc "取消 18:00-20:00 这一场"` (substitute the copied range), `control-badminton wait --text "申请退订？"` or `control-badminton wait --text "取消这一场？"`, then choose `control-badminton tap --text "再想想"` to back out or `control-badminton tap --text "申请退订"` / `control-badminton tap --text "取消这场"` to submit. The observable end state is the confirmation dialog closing and, after a real server response, the row updating or a cancellation failure message `取消没成功：<原因>`. Without real orders/network this journey cannot be reached on the offline verification emulator; record it as unverified rather than inserting fake orders.
- **Populated history (requires synced orders).** With real accounts and last week's orders synced, open 历史 and confirm the `上周抢到 N 场` subtitle, the `按账号` bars, and the `每天` counts add up to the same total. This needs real credentials and school history responses; it is not an offline journey.
- **Proof.** Artifacts `results-history/01-results-empty.*` and `02-history-empty.*` under `evidence/<run_id>/results-history/` show the real tab navigation and resulting empty states; they must still exist after `control-badminton cleanup`.

## Gotchas

- The bottom tab and the page header both use the label `结果` (tab as `content-desc`, header as text); always tap the tab with `tap --desc "结果"`. After tapping `历史`, wait for `上周抢到 0 场` because the header text alone is also `历史`.
- Empty history on a weekday still renders all seven day names; assert `上周抢到 0 场` and `没抢到`, not the exact number of nodes.
- Results/history data comes from real bookings and synced school orders; a fresh emulator has none. Do not seed Room or DataStore directly to make the cancel or populated-history bullets pass.
- The cancel dialog title differs by payment state (`申请退订？` for paid orders, `取消这一场？` for unpaid) and the confirm button mirrors it (`申请退订` vs `取消这场`). Check the order card's displayed state before choosing the wait text.
- Cancelling or refunding talks to the school service and can change real bookings. Only run that path against an account whose orders may actually be changed; it is not needed for the offline smoke proof.
