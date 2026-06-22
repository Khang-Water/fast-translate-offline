# Claude 9router / Headroom Checklist

Purpose: track what should be understood about removing Headroom from Claude while keeping 9router routing.

## Problem

- [ ] Explain that project-local `.claude/settings.local.json` was overriding global Claude routing.
- [ ] Explain why `ANTHROPIC_BASE_URL=http://127.0.0.1:8787` meant Claude was still pointed at Headroom.
- [ ] Explain why global `~/.claude/settings.json` already had the desired 9router route: `http://127.0.0.1:20128/v1`.
- [ ] Explain that Headroom also appeared as a Claude MCP server in `~/.claude/.claude.json`.

## Solution

- [ ] Explain why removing the project-local `ANTHROPIC_BASE_URL` override lets global 9router settings win.
- [ ] Explain why removing Headroom hooks prevents Claude from auto-bootstrapping Headroom on startup and Bash tool use.
- [ ] Explain why removing the Headroom MCP entry prevents Claude from trying to start the Headroom MCP server.
- [ ] Explain why existing non-Headroom Claude settings, like command permissions and Serena MCP, were kept.

## Impact

- [ ] Explain that Claude traffic should now route directly through 9router, not Headroom.
- [ ] Explain that Codex project Headroom hooks were not changed by this Claude-only request.
- [ ] Explain that a new Claude session may be needed for settings changes to fully apply.

## Learner Verification

- [ ] Restate the problem in your own words.
- [ ] Restate the solution in your own words.
- [ ] Answer: if a project-local Claude config sets `ANTHROPIC_BASE_URL`, why can it override the global router?
