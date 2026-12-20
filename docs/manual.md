# Flick Panel user manual

## Install and connect

1. Download the APK for your tablet from [GitHub Releases](https://github.com/alphasixtyfive/flick-panel/releases/latest). Use the universal APK if you are unsure which processor the tablet uses. Android may ask you to allow installation from your browser or file manager.
2. In Home Assistant, open the Security page of the account you want to use and create a long-lived access token. A dedicated non-admin account works for everyday dashboard use.
3. Open Flick Panel, enter your Home Assistant URL and token, then set a PIN for setup.
4. Add a few tiles and tap **Save changes**. Close settings when you’re ready to use the dashboard. To reopen setup, tap **Settings** or hold **Home**, then enter the PIN.

Tap the amber **Offline** indicator beside the clock to reconnect immediately. If Home Assistant rejected the token, tap **Replace token**, unlock setup with your PIN, and paste a new token.

Use HTTPS for remote connections. A private IPv4 address such as `http://192.168.1.5:8123` works on a LAN. Flick Panel stores the token using Android Keystore. To upgrade in place, install an APK signed with the same certificate. If you are moving from a development-signed Pilot APK to a signed release, export the layout before switching builds.

### Update Flick Panel

Tap the **Settings** gear in the top-right corner, enter the setup PIN, and open **Panel → Updates**. If a newer version is available, tap **Download update**, then **Install update**. If Android asks you to allow installs from Flick Panel, grant permission and return to the app. Enter the PIN to go straight back to **Updates** with the download ready. Tap **Install update** and confirm in Android.

## Favourites and rooms

Choose **Add tile** in setup and search by entity name, ID, or room. Choose a tile format and optionally give it a shorter label. **Standard** and **Wide** set its size in the grid. Choose **Accent** on supported tiles to tint the tile and its icon, or to colour a graph line. **Theme** follows the panel's colours. To reorder a tile, drag its handle or tap the handle to move it one place. On larger screens, the arrow buttons move a tile one place and the size button switches between Standard and Wide. The tile menu offers the same size choice when the button does not fit. Use the menu to remove a tile. **Undo removal** is available before saving. Tap **Preview layout** to see your draft on the full dashboard and check which tiles are visible at a glance. Tap a tile in the preview to edit it. Preview taps never send commands or open another app.

Under **Rooms**, choose which Home Assistant areas to show and set their order. Open a room to hide, show, resize, rename, recolour, or reorder controls. A custom name applies to that room. Use **Find a hidden control** to search by name, entity ID, or type. A room can show up to 32 controls. If the room is full, tap **Replace** beside the control you want and choose which visible control it should take the place of. Use **Switch** or **Dimmer** for dimmable lights. **Use automatic layout** restores that room's defaults. **Heating controls** determines whether assigned thermostats appear in rooms.

An action button shows its name once. A linked **Status timer** adds the remaining time and a progress fill while running. Pending actions show feedback until Home Assistant responds.

If Home Assistant disconnects, the tablet shows the last update time beside **Offline**. A history icon marks the last readings. A broken link marks unavailable controls. These values stay in memory and clear if access is rejected. Device controls wait for a connection. Local app shortcuts still work, including their individual PIN checks.

Choose **Icon** when editing a tile in Favourites or a room, then browse or search the built-in symbols. **Automatic** uses Flick Panel's default for that control.

Wide displays show the room list beside the tiles. On a small display, tap the room name to choose another room.
Swipe up in Favourites to see more tiles when they extend below the screen. The dots along the right edge show how far you have scrolled.

To pin an installed app, choose **Add tile** and tap **Apps** in the header. Open **Panel → Kiosk & pinning → Android Home app** in setup to make Flick Panel the launcher on a dedicated tablet. The Android Home gesture brings you back after using another app.

Edit an app tile in **Setup → Favourites** and turn on **Require setup PIN** to ask for your existing PIN each time Flick Panel opens that shortcut. NewTube shortcuts start with PIN protection. This also applies to launch requests from Home Assistant when the dashboard is showing.

### Keep Flick Panel on screen

Open **Setup → Panel → Kiosk & pinning**. The status tells you whether Android has pinned the screen or a device administrator is running a managed kiosk.

Leave pinning off to launch app shortcuts from the dashboard or Home Assistant. You can still require a setup PIN for individual shortcuts.

- **Screen pinning** uses [Android’s app pinning controls](https://support.google.com/android/answer/9455138). Open **Android security settings**, set a device PIN, pattern or password, enable app pinning and require the device lock to unpin. Return to Flick Panel, unlock setup, choose **Pin Flick Panel** and confirm in Android. Check that the status says **Pinned by Android**. Test the unpin gesture and device lock before leaving the tablet unattended.
- **Managed kiosk** is for tablets with an existing device administrator. The administrator must allowlist `app.flickpanel` for [Android lock task mode](https://developer.android.com/work/dpc/dedicated-devices/lock-task-mode). Launch the updated app in a new task after provisioning. Android can then lock it automatically. Confirm that the administrator can remove it from the allowlist to exit. The setup PIN cannot release a managed kiosk.

While pinned or managed, app shortcuts, external links, Android settings, backup file selection and update installation are unavailable. **Android Home app** lets you choose the launcher separately.

The PIN prompt closes after one minute without input. Setup locks after 90 seconds when pinned or managed, and after five minutes otherwise. Switching to another activity also locks setup. Unlock to return to unsaved layout edits.

### Example kitchen layout

See the [demo dashboard and room controls](screenshots/) for a starting point.

| Where | What to add | How to use it |
| --- | --- | --- |
| Favourites | A Slider tile for pendant lights, a Cover tile for the garden gate, and a Small graph tile for home power | Set brightness by dragging across the tile. Tap the gate to open or close it. The graph shows the last six hours when the sensor has recorded history. |
| Favourites | A Tasks tile for groceries, a Calendar tile for upcoming events, and a Music player tile for the kitchen speaker | Tap a tile to open the full list, calendar or player. |
| Kitchen room | Worktop lights, a window blind, a thermostat, and a dinner scene | Hold **Home** to enter setup. Open **Rooms → Kitchen** to choose which controls appear and in what order. |
| Home alerts | A binary sensor for high pollen | In **Panel → Home Assistant → Home alerts**, select the sensor and choose **On** as the state to show. |
| Idle display | A photo folder and a text sensor for the next appointment | Choose them under **Panel → Display**. Tap the clock to preview the result. |

## Choose a tile

| Tile | Use it for |
| --- | --- |
| Switch or Slider | Tap to switch a light on or off. Swipe a Slider tile to set brightness. The adjustments button opens colour and white-tone controls when supported. |
| Fan | Tap to turn a fan on or off and swipe to set its speed when the device supports those controls. |
| Cover | Operate blinds, shades, garage doors, or gates. A gate uses one tap and shows its current state. |
| Thermostat | See the current and target temperatures and adjust the target. |
| Value, Percentage or Small graph | Read a sensor, show a fill bar for a 0–100% sensor, or see recent numeric history. When history can’t refresh, the graph flags saved readings as stale and offers **Retry** while connected. |
| Button or Countdown | Run a scene, script, or button action. Link a timer to a Button or show it on its own as a Countdown. Enable confirmation for actions that deserve a second tap. |
| Selector or Number control | Choose one of a Home Assistant select entity's options or adjust a number using its configured range and step. |
| Music player | See the speaker name and its current track or status. Tap to open playback, volume, and the media library. When Home Assistant supports speaker power, **Turn on** wakes an off speaker without sending a playback command. |
| Tasks or Calendar | Check off and add items, restore completed items, or see the next seven days of events. |
| Person location | Show a person's Home Assistant picture and zone. Open the built-in map when Home Assistant supplies a position. |
| Vacuum | See the robot's status and battery. Tap to open its map and choose rooms to clean. |
| Image or Content reader | Show an image entity or open text such as a recipe from a sensor state or attribute. |
| Weather or Camera | See conditions and temperature on a weather tile, or tap a camera preview to open live video. |

The map loads [OpenStreetMap](https://www.openstreetmap.org/copyright) tiles as you browse. The map follows the panel’s light or dark theme automatically. Double tap a spot to zoom in there, pinch to adjust the view, or use the plus and minus buttons to zoom around the centre. Drag to explore and tap the crosshair to follow the person again. The current map stays visible while finer detail loads. The map needs internet access for new areas. The tablet caches recently viewed tiles. Tile requests reveal the area being viewed and your internet address to OpenStreetMap. Names, exact marker coordinates and Home Assistant credentials stay on the tablet.

## Cameras and talkback

Pin a camera to Favourites for a quick preview, or open it from the Cameras tab. On compatible cameras, **Talk** turns on the microphone and **End call** returns to listening. The [camera intercom guide](intercom.md) shows both states, covers native WebRTC and go2rtc setup, and includes an example for adding a porch light and gate to the viewer.

Flick Panel can show the last saved preview as the camera loads or when it goes offline. The tablet keeps previews in its private cache for up to three days, scoped to the current Home Assistant connection. Use **Clear cache** in Android's Flick Panel app settings to remove them. The viewer shows **Live** once video starts.

## Vacuum map and rooms

Add a vacuum tile and choose its map image. If the vacuum reports its battery through a separate sensor, select that sensor under **Battery sensor**. A panel supports one vacuum.

Map the vacuum's segments to areas in its Home Assistant entity settings. Flick Panel lists those rooms beside the map on tablets and beneath it on phones. Select rooms to clean them individually, or leave the selection empty to clean everywhere if the vacuum supports it. Pinch to zoom the map and tap **Fit map** to return to the full floor plan. [Home Assistant room mapping](https://www.home-assistant.io/actions/vacuum.clean_area/)

## Appearance, alerts, and photos

- **Appearance** has Graphite, Charcoal amber, Porcelain, and Android colours, plus **Higher contrast** and **Reduce motion**.
- Under **Panel → Home Assistant**, choose a text source for **Home message** or select the sensor states that should appear as **Home alerts**. When an alert supplies named entries in its `items` attribute, Flick Panel shows the count next to the alert name. Tap the alert to read the entries.
- With **Wall display** on, automatic screensaver brightness dims to at most 8% between 22:00 and 07:00 local time. A manual screensaver level overrides the schedule. The dashboard brightness stays unchanged.
- Set **Panel → Display → Idle photos** to a Home Assistant media folder or an album exposed by your Home Assistant server. Choose **Use this folder** and save, then tap the dashboard clock to preview it.
- Under **Panel → Display → Screensaver message**, choose a Home Assistant text sensor or input text. The message appears beneath the date on the photo clock. The dashboard has a separate **Home message** setting.
- **Dashboard brightness** can follow Android or use a fixed level. **Screensaver brightness** sets the backlight for the clock and photos. **Reset** returns to 55% for photos or 13% for the clock alone. **Wall display** keeps Flick Panel awake while it is visible.
- **Screensaver timeout** defaults to five minutes of dashboard inactivity. Set it to **Never automatically** to leave the timing to a Home Assistant automation or a tap on the clock.

Create a [Template sensor](https://www.home-assistant.io/integrations/template/#creating-a-template-helper-from-the-user-interface) in Home Assistant, or use an existing text sensor or input text helper. On the tablet, select it under **Panel → Display → Screensaver message**.

For an appointment, return a short line such as `17:30 · Football practice` and leave the result empty when there is nothing to show. Use a shared calendar or a time-only message for a tablet in a common area. The [Calendar integration](https://www.home-assistant.io/integrations/calendar/) exposes the next event and provides a separate action to list events.

## Backup and restore

Open **Panel → Backup & restore** in setup. Export the last saved layout, or choose **Save and export** to include edits from this setup session. To restore, select a backup and review its summary before replacing the layout. Use the same Home Assistant instance so entity IDs match. The layout includes tiles, rooms, appearance, and the photo folder reference. Keep the connection token and setup PIN available separately.

Setup locks after five minutes of inactivity. Enter the PIN again to continue applied edits while Flick Panel remains running.

## Home Assistant actions and tablet sensors

Under **Panel → Home Assistant → Tablet link**, name the tablet and tap **Link tablet**. It appears under Home Assistant's Mobile App integration. Add the [optional Flick Panel integration](https://github.com/alphasixtyfive/flick-panel-home-assistant) through **Settings → Devices & services** after installing it on the server.

The **Display** switch and Flick Panel actions can blank or wake the dashboard, show the clock, set brightness, switch tabs, open or close a viewer, and launch a saved Android app. Actions reach Flick Panel while it is in the foreground. Android manages physical display power and the lock screen. The brightness action temporarily overrides the saved dashboard level. The screensaver limit still applies, and the **Display mode** sensor reports the resulting level.

A linked tablet can report battery level and temperature, charging and power source, Battery Saver, display mode, Wi-Fi signal, and ambient light. The available readings depend on the hardware. Flick Panel sends no location updates. You can disable the Mobile App location entity in Home Assistant.

Existing automations can use the tablet's Mobile App notify action. Replace the action name with the one Home Assistant created for your tablet.

```yaml
action: notify.mobile_app_kitchen_panel
data:
  message: command_flick_panel
  data:
    command: open_camera
    camera: camera.front_gate
```

| Command | Data |
| --- | --- |
| `wake`, `sleep`, `show_clock`, `close_viewer` | |
| `set_brightness` | `level` from 1 to 100, or `auto` |
| `keep_awake` | `enabled` as `true`, `false`, or `auto` |
| `show_page` | `page` as `favourites`, `rooms`, or `cameras` |
| `open_camera` | `camera` as a saved camera entity ID |
| `open_tile` | `entity_id` as a saved camera, player, list, calendar, map, reader, or vacuum |
| `launch_app` | `package_name` as a saved Android shortcut |
