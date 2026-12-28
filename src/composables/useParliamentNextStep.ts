import { computed, type ComputedRef, type Ref } from "vue";
import { useCivicActionCopy } from "@/composables/useCivicActionCopy";
import { useCivicContext } from "@/composables/useCivicContext";
import type {
  CitizenshipRelease,
  LedgerClock,
  ParliamentAttempt,
  ParliamentMemberAction,
  Referendum,
  ReferendumCreation,
} from "@/types/parliament";

/** The one thing a citizen can usefully do now, or `rest` when there is none. */
export interface ParliamentNextStep {
  kind: "duty" | "vote" | "propose" | "rest";
  title: string;
  detail: string;
  button: string;
  /** The attempt or referendum that the button opens. */
  subject: string;
}

const byHeight = (left: string | null, right: string | null) => {
  if (left === right) return 0;
  if (left === null) return 1;
  if (right === null) return -1;
  return BigInt(left) < BigInt(right) ? -1 : 1;
};

/** An absence is only for a member who cannot serve; it is never a next step. */
const NEEDS_AN_ANSWER: ReadonlySet<ParliamentMemberAction["kind"]> = new Set([
  "RECORD_INVITATION_RESPONSE",
  "ENDORSE_PUBLIC_FINDING",
]);

/** Both Wallet and Parliament show only duties offered by the signed account read. */
export const useNextDuty = () => {
  const { t, count, aboutHeight } = useCivicContext();
  const { bodyLabel } = useCivicActionCopy();

  const until = (height: string | null, clock: LedgerClock | null) =>
    height === null
      ? ""
      : [
          t("Possible until block {height}", { height: count(height) }),
          clock ? aboutHeight(height, clock) : "",
        ]
          .filter(Boolean)
          .join(" · ");

  return (
    attempts: readonly ParliamentAttempt[],
    clock: LedgerClock | null,
  ): ParliamentNextStep | null => {
    const duty = attempts
      .flatMap((attempt) =>
        attempt.actions
          .filter((item) => NEEDS_AN_ANSWER.has(item.kind))
          .map((item) => ({ attempt, item })),
      )
      .sort((left, right) =>
        byHeight(left.item.deadline_height, right.item.deadline_height),
      )[0];
    if (duty) {
      const body = bodyLabel(duty.item.body);
      const invited = duty.item.kind === "RECORD_INVITATION_RESPONSE";
      return {
        kind: "duty",
        title: invited
          ? t("You were chosen for the {body}", { body })
          : t("Endorse the finding of the {body}", { body }),
        detail: until(duty.item.deadline_height, clock),
        button: invited ? t("Answer") : t("Open this duty"),
        subject: duty.attempt.governance_attempt_id,
      };
    }

    return null;
  };
};

/** Order what needs this citizen by its deadline: duties first, then votes. */
export const useParliamentNextStep = (state: {
  release: Ref<CitizenshipRelease | null>;
  attempts: Ref<readonly ParliamentAttempt[] | null>;
  referenda: Ref<readonly Referendum[] | null>;
  creation: Ref<ReferendumCreation | null>;
  clock: Ref<LedgerClock | null>;
}): ComputedRef<ParliamentNextStep | null> => {
  const { t, count, aboutHeight, blocksDuration, quoted } = useCivicContext();
  const nextDuty = useNextDuty();
  return computed(() => {
    const { release, attempts, referenda, creation, clock } = state;
    if (!release.value?.is_citizen || !attempts.value || !referenda.value) {
      return null;
    }
    const duty = nextDuty(attempts.value, clock.value);
    if (duty) return duty;

    const vote = referenda.value
      .filter((row) => row.ballot?.action === "CAST_PLAIN_BALLOT")
      .sort((left, right) => byHeight(left.end_height, right.end_height))[0];
    if (vote) {
      return {
        kind: "vote",
        title: t("Waiting for your vote: {title}", {
          title: quoted(vote.proposal?.title ?? vote.referendum_id),
        }),
        detail: [
          t("Closes at block {height}", { height: count(vote.end_height) }),
          clock.value
            ? t("About {time} left", {
                time: blocksDuration(
                  BigInt(vote.end_height) - BigInt(clock.value.current_height),
                  clock.value,
                ),
              })
            : "",
        ]
          .filter(Boolean)
          .join(" · "),
        button: t("Vote"),
        subject: vote.referendum_id,
      };
    }

    const upcoming = referenda.value
      .filter((row) => row.status === "PROPOSED")
      .sort((left, right) =>
        byHeight(left.start_height, right.start_height),
      )[0];
    const detail = upcoming
      ? [
          t("The next vote opens at block {height}", {
            height: count(upcoming.start_height),
          }),
          clock.value ? aboutHeight(upcoming.start_height, clock.value) : "",
        ]
          .filter(Boolean)
          .join(" · ")
      : "";
    const title = t("Nothing needs you right now");
    if (creation.value?.available) {
      return {
        kind: "propose",
        title,
        detail:
          detail || t("You can put a question of your own to every citizen."),
        button: t("Propose a question"),
        subject: "",
      };
    }
    return { kind: "rest", title, detail, button: "", subject: "" };
  });
};
