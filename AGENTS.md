# Pixel Camera compatibility

Keep the experience and image processing as close as possible to stock Pixel Camera. Use the existing Pixel controls, capture and processing paths when they can work with the device. Discover lenses and other hardware capabilities from Camera2 and use that information in the stock controls. Only add a replacement control or processing fallback when the stock path cannot work, and scope it to the missing capability. Preserve GCam's RAW and HDR+ processing during compatibility changes.

Matching how Pixel Camera renders photos and video on a Pixel phone is a project requirement. Prioritize Google's original image processing, tuning where applicable, and capture-time Looks. Before introducing a visual fallback, establish which stock path is impossible on the target hardware and document the evidence and the expected visual difference. For fixes that leave rendering intact, use the simplest reliable implementation.

For Auto rear Photo zoom, preserve Pixel Camera's continuous zoom animator and one logical session wherever the device supports it with usable RAW. On FP4, test the Fairphone SAT request with the required Photo streams. Record the result or specific failure. Mark untested routes as pending verification. Pixel transition parity requires continuous zoom through the lens change.

Review every submitted device log end to end, including nonfatal errors and failures the user did not call out. Trace problems to the affected mode, lens, or pipeline stage. Fix the issues that can be addressed together and report unresolved failures and what evidence or device testing they need. Confirm the saved result is usable before treating a capture as successful.

Push completed changes for this repository directly to `main`. Check the remote head before pushing and preserve any concurrent commits.
