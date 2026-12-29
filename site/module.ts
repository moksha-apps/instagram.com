import { definePageModule, value, type Command, type Step } from "@moksha/page";
import { commands } from "./commands.ts";
import { buttonEvidence, viewEvidence, writeEvidence } from "./evidence.ts";
import { account } from "./identity.ts";
import { feeds, pictures, start } from "./start.ts";

/** Instagram slides its sheets in, and a control is covered until they rest. Each press waits a moment for its own unless it says how long. */
const patient = (command: Command<any>): Command<any> => (context, args) => {
  const plan = command(context, args) as { steps?: Step[] };
  if (!plan.steps) return plan;
  return { ...plan, steps: plan.steps.map(step => "target" in step ? { timeoutMs: 3_000, ...step } : step) };
};

export default definePageModule({
  start,
  readers: {
    ...feeds,
    account: value(account),
    writeEvidence: value(writeEvidence),
    buttonEvidence: value(buttonEvidence),
    viewEvidence: value(viewEvidence),
  },
  controls: { pictures },
  commands: Object.fromEntries(Object.entries(commands).map(([name, command]) => [name, patient(command)])),
  // Every command names the account it was asked for, so none can run for another.
  allowCommand: (doc, _, args) => {
    const owner = (args as { owner?: unknown } | null)?.owner;
    return typeof owner === "string" && owner.length > 0 && account(doc) === owner;
  },
});
