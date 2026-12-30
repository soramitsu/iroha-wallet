<template>
  <TechnicalDisclosure :summary="t('Technical details')">
    <div class="technical">
      <MetricList :items="facts" />
      <div class="technical-columns">
        <section>
          <h3>{{ t("Parliament bodies") }}</h3>
          <dl>
            <div
              v-for="(size, body) in capabilities.targetBodySizes"
              :key="body"
            >
              <dt>{{ bodyLabel(String(body)) }}</dt>
              <dd>{{ size }}</dd>
            </div>
          </dl>
        </section>
        <section>
          <h3>{{ t("Closed proposal inventory") }}</h3>
          <ul>
            <li v-for="kind in capabilities.supportedProposalKinds" :key="kind">
              <code>{{ kind }}</code>
            </li>
          </ul>
        </section>
      </div>
      <section>
        <h3>{{ t("Exact Torii routes") }}</h3>
        <ul>
          <li v-for="route in capabilities.supportedRoutes" :key="route">
            <code>{{ route }}</code>
          </li>
        </ul>
      </section>
    </div>
  </TechnicalDisclosure>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { MetricList, TechnicalDisclosure } from "@/components/ui";
import type { MetricItem } from "@/components/ui/MetricList.vue";
import { useCivicActionCopy } from "@/composables/useCivicActionCopy";
import { useCivicContext } from "@/composables/useCivicContext";
import type { GovernanceCapabilitiesV1 } from "@/types/iroha";

const props = defineProps<{ capabilities: GovernanceCapabilitiesV1 }>();
const { t, count } = useCivicContext();
const { bodyLabel } = useCivicActionCopy();
const facts = computed<MetricItem[]>(() => [
  {
    label: t("NetworkId"),
    value: props.capabilities.networkId,
    monospace: true,
  },
  { label: t("Block height"), value: count(props.capabilities.currentHeight) },
  { label: t("I105 prefix"), value: props.capabilities.networkPrefix },
  {
    label: t("Invitation"),
    value: t("{count} blocks", {
      count: count(props.capabilities.invitationPhaseBlocks),
    }),
  },
]);
</script>

<style scoped>
.technical,
.technical section {
  display: grid;
  gap: var(--space-4);
}

.technical-columns {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(240px, 1fr));
  gap: var(--space-5);
}

.technical h3 {
  margin: 0;
  font-size: 0.95rem;
}

.technical dl,
.technical ul {
  margin: 0;
  padding: 0;
  display: grid;
  gap: var(--space-2);
  list-style: none;
}

.technical dl > div {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
}

.technical dt {
  color: var(--color-text-muted);
}

.technical dd {
  margin: 0;
}

.technical code {
  overflow-wrap: anywhere;
  font-size: 0.78rem;
}
</style>
