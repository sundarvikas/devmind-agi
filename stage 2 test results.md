# Stage 2 Test Results

Date: 2026-04-01

## Scope

- API under test: `POST /api/sales/chat`
- Request body:
  ```json
  {
    "message": "<user input>"
  }
  ```
- Expected response shape:
  ```json
  {
    "reply": "<AI response>"
  }
  ```
- LLM backend: Ollama (`phi3:mini`) on `http://localhost:11434/api/generate`

## Test Cases and Results

### 1. BASIC SALES QUERY

- Input: `I want to buy a laptop`
- Output: HTTP 200, dynamic reply with follow-up questions (use-case, budget, preferences)
- Status: PASS (with reliability warning)
- Reason: Behavior is sales-oriented and non-hardcoded; one earlier run timed out before passing on retry.

### 2. DIFFERENT PRODUCT

- Input: `I need a phone`
- Output: HTTP 200, phone-specific guidance and clarifying questions
- Status: PASS (with reliability warning)
- Reason: Response adapts to product context and does not reuse laptop-specific language; one earlier timeout observed.

### 3. CASUAL GREETING

- Input: `Hi`
- Output: HTTP 200, friendly greeting and engagement prompt
- Status: PASS
- Reason: Natural sales greeting and user engagement present.

### 4. RANDOM INPUT

- Input: `asdfghjkl`
- Output: HTTP 200, graceful clarification request
- Status: PASS
- Reason: Handles nonsense input without crashing.

### 5. COMPLEX QUERY

- Input: `I need a laptop for gaming under 80k with good GPU`
- Output: HTTP 200, relevant gaming/performance guidance with clarifying questions
- Status: PASS
- Reason: Response remains relevant and consultative.

### 6. MULTIPLE REQUESTS (CONSISTENCY)

- Input 1: `I want to buy a laptop`
- Input 2: `I want to buy a laptop`
- Output: HTTP 200 for both, non-identical responses
- Status: PASS
- Reason: Variability confirms active model behavior, not static template output.

### 7. EDGE CASE - EMPTY INPUT

- Input: `` (empty string)
- Output: HTTP 200, non-empty reply
- Status: PASS (quality concern)
- Reason: No crash, but output quality degraded (overlong and noisy multi-turn style text in one run).

### 8. ERROR CASE - OLLAMA DOWN

- Simulation: force-stopped Ollama processes; confirmed `LISTEN_COUNT=0` on port 11434
- Input: `I want a laptop`
- Output: HTTP 200 with fallback: `Sorry, I couldn't process your request right now.`
- Status: PASS
- Reason: Fallback handling works exactly as designed.

## Validation Rules Coverage

- HTTP status: 200 observed for successful and fallback paths.
- Response structure: `reply` field present for successful calls.
- Null/empty handling: no null replies in successful runs.
- Hardcoded-pattern check: responses show semantic variation and context adaptation.

## Response Quality Assessment

- Relevance: Good for product-oriented prompts.
- Helpfulness: Good follow-up questioning style.
- Sales behavior: Present and generally consistent.
- Natural language quality: Mostly strong; occasional verbosity and drift under weak/empty input.

## Issues Found

1. Intermittent latency/timeouts during some runs.
2. Empty-input response quality can drift into overlong or synthetic dialogue output.
3. Fallback returns HTTP 200 (acceptable for conversational UX, but API consumers may expect 5xx/4xx signals).

## Prompt Engineering Fixes Suggested

1. Add strict output constraints:
   - Keep response 2-5 sentences.
   - Ask at most 2 follow-up questions.
   - Never fabricate multi-turn dialogue.
2. Add input-normalization behavior:
   - If input is empty/unclear, ask one concise clarification question.
3. Add sales intent structure:
   - Summarize need in one line.
   - Ask one qualifier (budget/use-case/brand).
   - Offer one next-step recommendation.
4. Add safety and style constraints:
   - No markdown bullets in reply.
   - No hallucinated specs or pricing claims unless user asked.
5. Add fallback-safe generation hints:
   - "If uncertain, ask a clarifying question rather than inventing details."

## Final Verdict

- Ollama integration: WORKING
- Readiness for next stage (memory system): CONDITIONALLY READY
  - Recommended before promotion: tighten prompt constraints for weak-input quality and reduce latency exposure.
