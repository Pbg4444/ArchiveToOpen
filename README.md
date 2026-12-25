# Archive To Open (ColorOS 17 Global)
[LSPosed module](https://github.com/Xposed-Modules-Repo/eu.pbg4444.archivetoopen)

An Xposed module that turns the App info page's new *Archive* button back into *Open*:

- **Installed apps**: Open takes the place of Archive.
- **System apps**: Open is back as well, for every app that can be launched.
- **Archived apps**: nothing changes, so the Restore button still works.
- **Work profile and cloned apps**: Open launches the copy the page is showing.

With the module on, you can't archive an app from its App info page.

libxposed API 102 - Android SDK 37

Written against Settings 17.0.0, tested on ColorOS 17.0.1.202 EU

## Setup

Enable the module in an API 102 framework such as Vector with the scope it asks for (Settings), then reboot.

It logs `flow hooks installed` under the `ArchiveToOpen` tag. `flow hooks unavailable` means your Settings version is different and the module is using its fallback, which also hides the Restore button of archived apps.

## Build

`gradle assembleRelease` with JDK 17 and Android SDK 37, or the GitHub Actions workflow.

Made by Claude Code <3
