# LotLines (Android)

Native Android architectural floor-plan studio built with **Kotlin**, **Jetpack Compose**, **Material 3**, and **Firebase AI Logic**.

## Features

- **1 ft Grid Blueprint Drafting**: Draw exterior and interior walls with elbow snapping and vertex magnets, shorten free ends by dragging back, place 3 ft doors (tap to flip swing) and 3 ft windows, erase by trail or box/U-shape region, pan/zoom/fit, move rooms or the full plan, and measure with Tape mode.
- **3D Massing & Walkthrough**: Switch between 2D Plan and interactive 3D Orbit or eye-height Walk mode with wall collision and touch joystick navigation.
- **Arch (Architecture AI)**: Powered by Firebase AI Logic (`gemini-4-hydrogen` with automatic `gemini-3.5-flash-lite` failover and App Check). Ask Arch to draft new houses, edit rooms/openings, run architectural reviews, or trace a floor-plan sketch photo via the Android Photo Picker.
- **Photoreal Render (AI)**: Transform your current 3D view into a stylized architectural preview (`gemini-nano-banana-2.1`) across Modern Farmhouse, Rustic Cabin, Contemporary, and Craftsman styles.
- **On-Device CAD, BIM, 3D & Print Exports**: Generate and share scaled **PDF** sheets (with title block and north arrow), **SVG**, **DXF (R12)**, **PNG**, **OBJ 3D**, and **IFC4 BIM** files directly on device via Android `FileProvider`.
- **Material Take-Off & IRC Screening Check**: Real-time wall linear-foot quantities (`2×6` exterior, `2×4` interior), opening counts, room schedule with inline renaming, and IRC room/egress checks.
- **Local Multi-Project Workspace**: Automatic local persistence of multiple floor-plan projects and Arch chat history with 60-step undo/redo.
