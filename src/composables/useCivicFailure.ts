import { useCivicContext } from "@/composables/useCivicContext";

/** `failed` means nothing was sent; `rejected` is the ledger's own verdict. */
export type CivicFailureStage = "failed" | "rejected";

/**
 * Plain sentences for the refusals a person can meet while signing.
 *
 * The ledger and the SDK answer in technical English. The first matching rule
 * says what happened and what would change it; the original text stays in the
 * technical details of the dialog.
 */
export const useCivicFailure = () => {
  const { t } = useCivicContext();

  const rules: ReadonlyArray<[RegExp, () => string]> = [
    [
      /insufficient|not ?enough/iu,
      () =>
        t(
          "This wallet does not have enough for this and the network fee. Add funds, then try again.",
        ),
    ],
    [
      /proposer's referendum .* has not closed/iu,
      () =>
        t(
          "Your last question is still running. You can propose another when it closes.",
        ),
    ],
    [
      /start_height must be|voting window must have/iu,
      () =>
        t(
          "The dates you chose were no longer allowed when the network read them. Go back and choose them again.",
        ),
    ],
    [
      /only a citizen|citizen not found|citizenship (is )?required/iu,
      () => t("Only citizens can do this. Check your citizenship first."),
    ],
    [
      /bond cannot be released while the citizen's referendum/iu,
      () =>
        t("Your own question is still running. You can leave when it closes."),
    ],
    [
      /bond cannot be released/iu,
      () =>
        t(
          "Something still holds your bond. The Parliament page shows what it is.",
        ),
    ],
    [
      /bond amount below minimum|lock (duration )?shorter than minimum/iu,
      () =>
        t(
          "The network now asks for a larger amount or a longer lock. Go back and choose again.",
        ),
    ],
    [
      /referendum (is )?(not active|closed|already closed)/iu,
      () => t("Voting on this question is not open now."),
    ],
    [
      /(invitation|finding) window closed|invitations are not open/iu,
      () => t("The time to answer has passed."),
    ],
    [
      /not permitted|permission/iu,
      () =>
        t(
          "This wallet does not have permission for this. Ask the people who run the network.",
        ),
    ],
    [
      /only .*escrows? |escrow not found|before payment is marked|accept own escrow/iu,
      () =>
        t(
          "This case has moved on since you opened it. Close this and look at its current state.",
        ),
    ],
    [
      /voting mode disabled|referenda are not selected/iu,
      () => t("Voting is switched off on this network."),
    ],
    [
      /expired before finalized|transaction expired/iu,
      () =>
        t(
          "The network did not record this in time. Nothing changed, so you can try again.",
        ),
    ],
    [
      /fetch failed|timed? ?out|unavailable|network request|ECONN|ENOTFOUND|\b50[234]\b/iu,
      () =>
        t("The network did not answer. Check your connection and try again."),
    ],
  ];

  const explainFailure = (message: string, stage: CivicFailureStage): string =>
    rules.find(([pattern]) => pattern.test(message))?.[1]() ??
    (stage === "rejected"
      ? t(
          "The network checked this and refused it. Nothing you asked for was changed.",
        )
      : t("Nothing was signed. Go back, check the details and try again."));

  return { explainFailure };
};
