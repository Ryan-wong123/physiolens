# UI/UX policy

## Scope and application

Read and apply this policy when its subject matter is relevant, as directed by the root `AGENTS.md`. Follow the project constitution, approved Spec Kit artifacts and applicable scoped instructions. Resolve material conflicts before affected work. Use existing project tooling and conventions; do not introduce a framework, service, paid dependency, custom validator or new documentation artifact solely because this policy mentions it. Requirements below apply where relevant to the approved scope and risk. Record unavailable required checks separately from genuinely inapplicable checks. Never claim unperformed verification, exceed authorization or weaken requirements to obtain a pass.

## Core requirements
- Follow approved designs and established visual language; maintain consistent typography, spacing, colors and component behavior.
- Support required viewports, input methods and platform conventions; provide appropriate loading, empty, error and success states.
- Consider keyboard access, focus, labels, contrast, readable text and accessibility requirements. Avoid clipping, overlap and broken navigation.
- Exercise important workflows visually and interactively with actual runtime/browser/device tools when available; record evidence where required. Static checks do not prove visual correctness.

## Design discovery and consistency
- Read approved prototypes, design references, existing components, tokens and platform conventions. Identify primary user flows, supported viewports, input modes, languages and accessibility requirements. Preserve established visual identity; do not introduce unrelated redesigns.
- Reuse design tokens/components for typography, spacing, color, iconography and interaction. Maintain clear hierarchy, alignment and consistent states. Avoid excessive decorative elements that obscure usability.
- Design responsive/adaptive behavior for supported sizes and orientations. Handle long content, text scaling, localization and overflow without clipping, overlap or inaccessible controls.

## Interaction and accessibility
- Provide appropriate loading, empty, success, error, disabled and retry states. Preserve useful user input after recoverable failures. Prevent duplicate submissions where relevant; make destructive operations clear and appropriately confirmed.
- Support applicable keyboard, touch, mouse, controller and assistive input. Ensure meaningful labels, focus order, visible focus, semantic roles, accessible names and readable contrast; avoid relying on color alone. Respect reduced-motion preferences where relevant.
- Provide understandable feedback, clear navigation and recoverable errors. Avoid misleading affordances, dead buttons, fabricated data presented as real or dark patterns. Use realistic representative content and distinguish prototypes from production.
- For games consider HUD readability, input remapping, pause/menu navigation and resolution scaling where required. For mobile consider safe areas, virtual keyboards, rotation and platform back behavior. For desktop consider resizing and keyboard shortcuts where applicable.

## Visual and functional verification
- Exercise representative workflows with the actual browser, device, engine or UI runtime when available. Inspect supported sizes, state transitions, input methods, error paths and accessibility behavior using appropriate tools.
- Compare rendered output with approved references; inspect text overflow, missing resources, focus, contrast, layout and interaction. Record screenshots or other evidence when required, avoiding sensitive data.
- Static code review or successful compilation does not prove visual correctness. If runtime tools are unavailable, record the outstanding checks and do not claim visual acceptance.
- Update affected existing design/acceptance artifacts and resolve issues before completing required UI gates. Apply `assets.md` when resources are involved and `testing.md` for evidence.

## Design system and product behavior
- Identify the primary audience, tasks, information hierarchy, existing design system and approved visual references. Derive acceptance criteria for important flows; use reusable components and semantic tokens instead of one-off styles when the project supports them.
- Preserve consistent visual hierarchy, typography, spacing, contrast, iconography, motion and interactive affordances. Use platform conventions and avoid copying unrelated designs or changing existing branding without approval.
- Cover first use, onboarding, normal use, loading, empty, offline, error, permission denied, partial success and recovery states where relevant. Make destructive actions clear, prevent duplicate submissions and preserve user input when safe. Provide meaningful feedback rather than fake success indicators.
- Design for supported viewport sizes, orientations, text scaling, zoom, high-density displays, safe areas, input devices and long content. Avoid fixed dimensions that break supported layouts; test minimum and maximum supported sizes.
- For localization, externalize user-facing strings where the architecture supports it; consider expansion, right-to-left layout, pluralization, date/time/number formats and culturally appropriate content. Do not claim language support without verification.

## Accessibility and inclusive interaction
- Follow approved accessibility targets and applicable platform standards. Where relevant, verify semantic structure, accessible names, labels, focus order, keyboard operation, visible focus, contrast, text resizing, screen-reader announcements and alternatives for non-text content.
- Ensure dialogs, menus and custom controls manage focus and keyboard interaction appropriately; avoid keyboard traps. Provide non-color cues, meaningful error messages, adequate target sizes and alternatives to gesture-only interactions.
- Respect reduced-motion and other applicable user preferences; avoid harmful flashing, intrusive animation or forced time limits unless required and safely handled. For audio/video, provide captions, transcripts or alternatives when required.
- For games, assess HUD readability, input remapping, controller focus, pause behavior and accessible feedback. For mobile/desktop, verify platform navigation, permission prompts, safe areas and input method interactions.
- Do not claim a formal accessibility conformance level solely from automated checks. Use manual and assistive-technology verification where required and available.

## Visual acceptance and evidence
- Inspect actual rendered screens using supported runtime tools. Compare against approved references and exercise representative workflows, including failure and recovery. Check clipping, overflow, missing assets, contrast, alignment, focus and interaction state.
- Capture representative screenshots or recordings when required, noting viewport/device, state and tested revision. Redact private data. Use visual regression tooling if already present or authorized; distinguish intentional changes from regressions.
- Verify interaction semantics and real backend integration where applicable; a screenshot is not proof of working behavior. Coordinate with testing, assets, security and performance policies.
- Do not introduce dead controls, misleading affordances, fabricated production data, unauthorized redesigns or manipulative dark patterns. If runtime or accessibility tooling is missing, document exactly what remains unverified. Required visual/interaction gates stay open.
