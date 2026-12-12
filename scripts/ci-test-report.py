#!/usr/bin/env python3
"""Expose actual JUnit failures as bounded Actions annotations, not just Gradle's stack."""
import pathlib
import xml.etree.ElementTree as ET


def escape(text):
    return text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")


for root in (pathlib.Path("android/app/build/outputs/androidTest-results"),
             pathlib.Path("android/app/build/test-results")):
    for path in root.rglob("*.xml"):
        try:
            tree = ET.parse(path)
        except ET.ParseError:
            continue
        for case in tree.iter("testcase"):
            for tag in ("failure", "error"):
                for failure in case.findall(tag):
                    title = f"{case.get('classname', '')}.{case.get('name', '')}"
                    text = (failure.get("message", "") + "\n" + (failure.text or ""))[:3500]
                    print(f"::error title={escape(title)}::{escape(text)}")
