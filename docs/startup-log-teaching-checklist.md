# Startup Log Teaching Checklist

## Problem
- [ ] Separate Android/runtime noise from app-owned startup work.
- [ ] Explain why `SpokenNormVi loaded ...` matters: it is a real model load, not system noise.
- [ ] Explain why hidden warmup is a bug: progress totals omitted `Norm`, so UI/logs underreported work.
- [ ] Explain why `MtDebug` token logs are costly: token string formatting happens before logging.

## Branches
- [ ] Ignore non-actionable logs: `.dm`, ANGLE/OpenGL wide gamut, `ion`, compat changes.
- [ ] Treat debugger wait as launch/config issue, not app startup code.
- [ ] Optimize app-owned work only: model warmup accounting and debug log gating.

## Solution
- [ ] `loadModelsForFlow` now counts `Norm` when VI is source for current or preloaded reverse flow.
- [ ] Spoken-norm warmup now updates status and progress after its work finishes.
- [ ] MT token tracing now requires `BuildConfig.DEBUG && Log.isLoggable("MtDebug", Log.DEBUG)`.

## Edge Cases
- [ ] `VI->EN`: `Norm` counted on source side.
- [ ] `EN->VI` with reverse preload: `Norm` counted on target side because reverse source is VI.
- [ ] Warmup failure still advances progress like other model tasks, but logs error.

## Why This Matters
- [ ] Startup progress now matches real work.
- [ ] First VI translation should avoid surprise spoken-norm load.
- [ ] Normal startup logs reveal fewer debug internals and avoid token-format overhead.

## Quiz
- [ ] Why is `SpokenNormVi` different from OpenGL/compat log lines?
- [ ] Which flow needs `Norm`: `VI->EN`, `EN->VI`, or both when reverse preload is enabled?
- [ ] Why is guarding `Log.d` call not enough unless token formatting is inside the guard?
