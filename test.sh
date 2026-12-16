#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
javac --release 8 -encoding UTF-8 -d "$work" src/com/fortegt/obd/{Obd,Telemetry,BufferedCsv,CsvLog,PerformanceLog,PollPlan,Generation,DashboardStyle,NeonLayout,LoggerLayout,UsbCsvExport,DiscoveryDrain}.java test/com/fortegt/obd/*.java tools/RenderPreview.java
java -ea -cp "$work" com.fortegt.obd.ObdTest
java -ea -cp "$work" com.fortegt.obd.NextVersionTest
java -ea -cp "$work" com.fortegt.obd.PerformanceLogTest
java -ea -cp "$work" com.fortegt.obd.UsbCsvExportTest
javac --release 8 -encoding UTF-8 -cp "$work" -d "$work" desktop/mocks/android/{bluetooth,os}/*.java src/com/fortegt/obd/{BluetoothAttempt,SerialSession}.java desktop/*.java
java -ea -cp "$work" com.fortegt.obd.AttemptCheck
java -ea -cp "$work" com.fortegt.obd.SessionCheck
if [[ $# -gt 0 ]]; then
  mkdir -p "$1"
  for style in horizon track obsidian; do
    java -Djava.awt.headless=true -cp "$work" com.fortegt.obd.RenderPreview "$1/Forte-OBD-0.4.1-${style}-preview.png" demo "$style"
    java -Djava.awt.headless=true -cp "$work" com.fortegt.obd.RenderPreview "$1/Forte-OBD-0.4.1-${style}-offline.png" offline "$style"
    java -Djava.awt.headless=true -cp "$work" com.fortegt.obd.RenderPreview "$1/Forte-OBD-0.4.1-${style}-bounds.png" bounds "$style"
  done
  for mode in logger-demo logger-offline history; do
    java -Djava.awt.headless=true -cp "$work" com.fortegt.obd.RenderPreview "$1/Forte-OBD-0.4.1-${mode}.png" "$mode" horizon
  done
  java -cp "$work" com.fortegt.obd.PerformanceLogTest "$1/Forte-Performance-synthetic.csv"
fi
