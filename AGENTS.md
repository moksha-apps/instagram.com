# Instagram for Android

Read `mstack/START.md` from the applet's pinned guide first. If there is no pin, use the matching Moksha checkout's guide. Without either, use the [reviewed MStack guide](https://github.com/nirvanacp/mstack/blob/b239d5b85543328c68567f7d34f4dfd35c94af77/START.md). Follow MStack's safety and repository guidance. Open its release procedure only for a release request.

Read the relevant [spec](SPEC.md) and [tasks](TODO.md). Reconcile affected tasks when interpreting the spec, implementing features or confirming support. Follow MStack's `skills/mstack-commit/SKILL.md` for each applet commit. Keep the detailed change record in the commit body.

## Local constraints

Check the [manifest](moksha.json), [build steps](README.md) and [local checks](CONTRIBUTING.md). Use only the default Dev build for development. Never sign or publish a release. Keep private data out of Git.

Keep website reads in `site/` and Compose screens in `src/main/java/applet/`. Require matching mobile and desktop owners before showing messages, drafts or running a queued action.

Avoid `npm start` because its adb commands omit the device serial. Ask separately for each phone install, upgrade or removal. This app already has a signing identity. Never use `--first`.
