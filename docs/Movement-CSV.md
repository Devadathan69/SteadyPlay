# Live movement CSV

Both games feed the same events to independent Raw, tuned One Euro and calibrated Personalized comparisons while you play. The assisted comparisons use full strength; your actual character follows the selected mode and strength. An uncalibrated session has only Raw and One Euro. This is a same-input comparison, not three trials with human feedback.

- **Rover:** After finishing a drive or switching to **Replay**, open **Device → Save movement CSV…**. The **Compare results** sheet also offers the movement CSV. Its **Copy summary as CSV** is a separate export with estimated hold and turn metrics.
- **Range Lab:** With **Map** on, choose **Save CSV** next to the map once you have started moving. You can also save from **Replay** or after the recording freezes. Standard is the in-game name for tuned One Euro.

Each row describes one reference lane just after processing one event. Group by `event_index` within the file; distinct events can share `elapsed_ms`. The `played_mode` and `played_strength_pct` columns identify the player's active settings, not the reference lane. `END` captures the endpoint at save time in Range Lab, or at the close of the recording in Rover. Range Lab also records `CONFIG` on changes to applied assist. There is no gameplay logging during calibration.

| Columns | Meaning |
|---|---|
| `stick_x`, `stick_y` | Normalized steering in stick radii (right and down are positive), for the named lane. Raw is normalized but not smoothed. |
| `world_x`, `world_y_or_z` | Simulated rover coordinates, or Range Lab x/z in metres. |
| `steering_update_ns` | Software work to apply one movement update for this lane. Blank for non-move events. This is not sensor-to-display latency, overall frame cost or gameplay response delay. |
| `gates_passed`, `gates_missed`, `dock_ms` | Cumulative rover results; dock time is blank until reached. |
| `door_contacts`, `door_cleared`, `lateral_rms_cm` | Range Lab door contacts, clearance and lateral displacement. The RMS is blank until there is a movement interval to measure. |

The recording is held in memory, bounded by the drive's 30-second or event limit. Reset or a new calibration discards it. Saving uses Android's document picker; there is no automatic upload or transfer to Companion. The CSV excludes calibration samples, sensor readings, touch identifiers, screen locations, and aim or trigger events. Range Lab uses the same camera rotation in all comparisons; choose a fixed view to isolate left-stick performance.
