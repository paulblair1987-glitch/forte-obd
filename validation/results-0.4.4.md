# 0.4.4 local checks

The Windows build and Git Bash portable suite passed. The original three dashboard layouts are unchanged. Twelve 1920 x 720 portable previews rendered under out/previews. Nine desktop serial cases passed, including replay of the ten physical readings with simulated end of stream, alongside permission and discovery tests, performance recording, CSV and USB checks. The additional desktop ParkedLimitCheck ran for 60,025 ms with 330 synthetic RPM readings before the timer stopped it. This count is simulated. The mock does not run the Android activity or Kia Bluetooth stack.

The release uses version code 9 and the original application identity. Both v1 and v2 signatures verified with the 0.4.3 certificate. Android 19 is still the minimum. Neither the settings-screen interaction nor stability is verified on hardware. Related driver logs remain in a separate local evidence folder. No changes to firmware, vehicle data requests or OS Bluetooth configuration.
