# Pixel Camera compatibility

Keep the experience and image processing as close as possible to stock Pixel Camera. Use the existing Pixel controls, capture and processing paths when they can work with the device. Discover lenses and other hardware capabilities from Camera2 and use that information in the stock controls. Only add a replacement control or processing fallback when the stock path cannot work, and scope it to the missing capability. Preserve GCam's RAW and HDR+ processing during compatibility changes.

Review every submitted device log end to end, including nonfatal errors and failures the user did not call out. Trace problems to the affected mode, lens, or pipeline stage. Fix the issues that can be addressed together and report unresolved failures and what evidence or device testing they need. Confirm the saved result is usable before treating a capture as successful.
