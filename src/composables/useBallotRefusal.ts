import { useCivicContext } from "@/composables/useCivicContext";
import type { Referendum } from "@/types/parliament";

/** Why this wallet cannot vote, and what would change that. */
export const useBallotRefusal = () => {
  const { t, count } = useCivicContext();
  return (referendum: Referendum, bondTooLow = false): string => {
    switch (referendum.ballot?.refusal) {
      case "CITIZENSHIP_REQUIRED":
        if (bondTooLow) {
          return t(
            "Your bond is below what the network asks for now. Add to it first.",
          );
        }
        return t(
          "Only citizens can vote. Become a citizen before voting closes and this vote opens to you.",
        );
      case "BALLOT_PERMISSION_REQUIRED":
        return t(
          "This vote is only for accounts that the network has invited. The people who run the network can add you.",
        );
      case "BALLOT_SLASHED":
        return t(
          "Part of your lock was taken as a penalty, so this vote can no longer be changed. The rest returns when the lock ends.",
        );
      case "BALLOT_CAPACITY_REACHED":
        return t(
          "Voting is full for the moment. This is a limit of the network, not something you did. You can vote when the locks of earlier votes are released.",
        );
      case "PLAIN_VOTING_DISABLED":
        return t(
          "Voting is switched off on this network. You can vote again when a change to the network rules switches it on.",
        );
      case "NOT_OPEN_YET":
        return t("You can vote from block {height}.", {
          height: count(referendum.start_height),
        });
      default:
        return "";
    }
  };
};
