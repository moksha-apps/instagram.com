# Contributing to Instagram

Keep website reads in `site/` and Compose screens in `src/main/java/applet/`. Require matching mobile and desktop ownership before displaying messages or drafts. See the [site boundaries](docs/site.md) before changing an action.

## Start a change

Run these commands from the repository root. Replace the example branch and folder with names for your task. A worktree keeps your current checkout and its uncommitted work in place.

```sh
git fetch origin
git worktree add -b docs/local-setup ../instagram.com-local-setup origin/develop
cd ../instagram.com-local-setup
```

Use a short lowercase name such as `feat/search`, `fix/restore-scroll` or `docs/local-setup`. In a paired Moksha workspace, put this worktree in the corresponding applet directory of the other checkout instead. Never copy a working tree or link one checkout into another.

## Check your change

Set `MOKSHA_HOME` and `ANDROID_HOME` as described in the [README](README.md). Run `npm run check` from this directory. For app changes run `npm run build` and use the default Dev APK on an assigned emulator. Open a post from Home and go Back. Confirm the same feed position. For sharing and Direct, use controlled data and synthetic attachments. Check cancellation and return without sending. Opening Instagram does not prove delivery.

Run the existing site checks with `node --test src/test/site/*.test.mjs` on Node with TypeScript support. The [handoff checks](TODO.md#2-verify-account-actions) cover observed website changes and the limits of what those changes prove. Bind each change to one gesture, account and exact target. Check the final input and match a fresh site response before reporting success. Never retry an uncertain submission.

For a docs change, check the links and commands you touched. Review `git diff --check` and stage only your own paths. Keep private data, local paths, credentials and generated build outputs out of commits.

## Share the result

Follow the [applet commit guidance](AGENTS.md) for each focused change. Explain the previous behavior, the reason for the change and how it works now in the commit body. When sharing a task branch, open a pull request against `develop`. Describe what changed, how to reproduce it and what you verified. Put deferred work in [TODO.md](TODO.md) with an observable completion condition.

Leave `main` to the maintainers. A direct change on `develop` needs a specific maintainer request and a clean, current checkout. If a push is refused, stop and report it. Never force-push.
