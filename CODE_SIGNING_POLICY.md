# Code signing policy

Free code signing provided by [SignPath.io](https://about.signpath.io), certificate by [SignPath Foundation](https://signpath.org).

## What gets signed

Windows builds made by the [Release workflow](.github/workflows/release.yml) on GitHub-hosted runners, from the source in this repository:

- `zip-launcher.exe` (the portable build and the copy inside the installers)
- the uninstaller inside `zip-setup-x64.exe`
- `zip-setup-x64.exe` and `zip-setup-x64.msi`

Third-party files inside the installers, such as the NSIS and Tauri plugin DLLs, come from their upstream projects and are not signed by this project.

## Team

- Committers and reviewers: [sc0t6](https://github.com/sc0t6)
- Approvers: [sc0t6](https://github.com/sc0t6)

Every signing request is approved by hand. All team members use multi-factor authentication on GitHub and SignPath.

## Privacy

Zip has no telemetry, analytics or crash upload. It contacts only the services a feature needs: Mojang and Microsoft (game files, sign-in), Modrinth and CurseForge (content), Adoptium (Java fallback), GitHub (Horizon, Zip news and updates) and the Minecraft servers you add. Full policy: [zipclient.lol/privacy.html](https://zipclient.lol/privacy.html).
