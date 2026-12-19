---
paths:
  - "app/src/main/java/com/promptpix/ai/{MainActivity,AppScreens,V1FeatureUi,DeviceReadiness}.kt"
  - "app/src/main/java/com/promptpix/ai/ui/**/*.kt"
  - "app/src/main/res/**/*.xml"
---

# Aurix.Photos screens

## This app's design system

- Identity: the photo is the hero. Dark plum background, violet accent, warm amber for status.
- There are no shared tokens yet: colours and sizes are written in each screen, and only a dark theme exists. Don't add
  more loose values. When a task needs a colour, create or extend a theme file in `ui/` and use it there.
- Build a light theme only when asked. Name new tokens by purpose (surface, accent, status), so one can be added later.
- Tapping a style generates at once; press and hold combines up to 4. Don't add a review step in between.
- Generation is slow. Always show the real progress and a way to cancel, and keep the chosen photo and styles after a
  failure.

## Structure

- Screens show state and send events. Business logic, storage and network stay out of composables.
- Pass state down and events up. Keep screen state in one immutable class where the screen already works that way.
- Reuse an existing component before writing a new one. Move a pattern into a shared component at its second use.
- Add no UI library without asking.

## Every screen

- Handles loading, empty, error and success. An error says what happened and what to do next.
- Works in every theme the app has, at 320 dp width, and with 1.5x text. Nothing is cut off, overlaps or sits under the
  system bars or the keyboard.
- Touch targets are at least 48 dp. Icons that act have a content description; decorative ones have `null`.
- Text contrast is at least 4.5:1. Colour is never the only sign of a state.
- Long lists use lazy layouts with stable keys.

## Look and motion

- Material 3 is the base, not the finished look. Stay inside this app's own identity.
- Motion explains a change (what opened, what moved). Keep it short, interruptible, and respect reduced motion.

## Before saying it is done

Look at the screen itself, as a preview, render or screenshot, in each theme. If you couldn't see it, say so.
