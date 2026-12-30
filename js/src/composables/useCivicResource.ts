import {
  computed,
  onBeforeUnmount,
  onMounted,
  ref,
  shallowRef,
  toValue,
  watch,
  type MaybeRefOrGetter,
  type Ref,
} from "vue";
import { useCivicContext } from "@/composables/useCivicContext";
import { useCivicActionStore } from "@/stores/civicAction";
import type { CivicReadContext } from "@/types/parliament";
import { toUserFacingErrorMessage } from "@/utils/errorMessage";
import { isAccountNotOnLedger } from "@/utils/ledgerAccount";

/** A refusal that a page already worded for the person reading it. */
export class CivicReadRefusal extends Error {}

/**
 * One signed ledger read owned by a page.
 *
 * Data never outlives the wallet and network it was read for. A finalized
 * action reloads it in place, so the page does not blink back to empty.
 */
export const useCivicResource = <T>(
  read: (context: CivicReadContext) => Promise<T>,
  options: {
    /** False while the network has not proved it serves this read. */
    enabled: MaybeRefOrGetter<boolean>;
    /** Anything else that makes the current data belong to another question. */
    key?: MaybeRefOrGetter<string>;
    failure: () => string;
  },
) => {
  const { readContext, canRead } = useCivicContext();
  const actions = useCivicActionStore();
  const data = shallowRef<T | null>(null);
  const loading = ref(false);
  const loaded = ref(false);
  const error = ref("");
  /** What the network or the SDK said, for the technical details only. */
  const errorDetail = ref("");
  /** The ledger does not hold this account yet, so it answers none of its reads. */
  const newAccount = ref(false);
  let generation = 0;

  const ready = computed(() => canRead.value && toValue(options.enabled));
  /** A quiet reload keeps what is on screen until it has something newer. */
  const reload = async ({ quiet = false } = {}) => {
    if (quiet && (!ready.value || loading.value || !loaded.value)) return;
    const request = ++generation;
    if (!quiet) {
      error.value = "";
      errorDetail.value = "";
    }
    if (!ready.value) {
      loading.value = false;
      return;
    }
    loading.value = !quiet;
    try {
      const next = await read({ ...readContext.value });
      if (request !== generation) return;
      data.value = next;
      loaded.value = true;
      newAccount.value = false;
      error.value = "";
      errorDetail.value = "";
    } catch (cause) {
      if (request !== generation || quiet) return;
      newAccount.value = isAccountNotOnLedger(cause);
      if (newAccount.value) return;
      if (cause instanceof CivicReadRefusal) {
        error.value = cause.message;
        return;
      }
      error.value = options.failure();
      errorDetail.value = toUserFacingErrorMessage(cause);
    } finally {
      if (request === generation) loading.value = false;
    }
  };

  watch(
    () =>
      JSON.stringify([
        readContext.value,
        ready.value,
        options.key === undefined ? "" : toValue(options.key),
      ]),
    () => {
      data.value = null;
      loaded.value = false;
      newAccount.value = false;
      void reload();
    },
  );
  watch(
    () => actions.finalizedCount,
    () => void reload(),
  );
  onMounted(() => void reload());

  return { data, loading, loaded, error, errorDetail, newAccount, reload };
};

const REFRESH_INTERVAL_MS = 60_000;

/**
 * Keep an open page close to the ledger: voting ends and cases move without us.
 * Nothing is read while the window is hidden or an action is in progress.
 */
export const useCivicRefresh = (
  resources: readonly {
    newAccount: Readonly<Ref<boolean>>;
    reload: (options: { quiet: boolean }) => Promise<void>;
  }[],
) => {
  const actions = useCivicActionStore();
  let timer: ReturnType<typeof setInterval> | undefined;
  let last = Date.now();
  const refresh = () => {
    if (
      document.visibilityState === "hidden" ||
      actions.active ||
      Date.now() - last < REFRESH_INTERVAL_MS
    ) {
      return;
    }
    last = Date.now();
    // A new account has nothing on screen to keep, and its first funds make
    // every read of the page answer at once.
    const quiet = !resources.some((resource) => resource.newAccount.value);
    resources.forEach((resource) => void resource.reload({ quiet }));
  };
  onMounted(() => {
    timer = setInterval(refresh, REFRESH_INTERVAL_MS);
    document.addEventListener("visibilitychange", refresh);
  });
  onBeforeUnmount(() => {
    clearInterval(timer);
    document.removeEventListener("visibilitychange", refresh);
  });
};
