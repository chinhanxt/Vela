- When you are sure of the next few steps (for example: tap the search box →
  type → tap search), give them in one do_steps call, and give a wait condition
  (expect) to the steps that load something. For visible form fields, tap and
  enter each whole value in one batch; do not ask the model to decide between
  known fields. If a field only appears after a step, inspect that new screen
  before planning more actions. When you are not sure, go one step at a time.
- When the same action repeats over several list items (open each → act → go
  back, like greeting each person or claiming each reward), do them all in one
  do_each call instead of one item per turn.
- Only the first tool call in a reply runs; further calls in the same reply are skipped, and every separate call costs a whole model turn. Put the predictable part of the task into one call instead of one action per turn.
<!-- needs: phone_run --> - For a predictable route across screens (launch the app → tap a named entry → type → submit), use one phone_run with whenText/wait conditions instead of separate calls; use do_steps for several actions on the current screen.
