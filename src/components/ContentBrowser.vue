<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import { openUrl } from "@tauri-apps/plugin-opener";
import Dropdown from "./Dropdown.vue";
import Modal from "./Modal.vue";
import ModItem from "./ModItem.vue";
import ModDetails from "./ModDetails.vue";
import VirtualList from "./VirtualList.vue";
import type { MenuItem } from "./KebabMenu.vue";
import { api, errorText, formatCount, type ContentKind, type ContentVersion, type SearchHit } from "../api";
import { useApp } from "../stores/app";
import { useNotify } from "../stores/notify";
import { useSettings } from "../stores/settings";

const props = withDefaults(
  defineProps<{
    kind: ContentKind;
    minecraft: string;
    loader?: string;
    installed: Map<string, { versionId: string; version: string }>;
    busy: Record<string, boolean>;
    addLabel?: string;
    placeholder?: string;
    notes?: Record<string, string>;
  }>(),
  { loader: "", addLabel: "+ Add", placeholder: "Search..", notes: () => ({}) },
);
const emit = defineEmits<{ install: [hit: SearchHit, version: ContentVersion | null] }>();
const app = useApp();
const notify = useNotify();
const settings = useSettings();

const query = ref("");
const category = ref("");
const sort = ref("relevance");
const source = ref(props.kind === "world" || !settings.ui.sources.modrinth ? (app.info?.curseforgeConfigured ? "curseforge" : "modrinth") : "modrinth");
const hits = ref<SearchHit[]>([]);
const total = ref(0);
const searching = ref(false);
const categories = ref<{ id: string; name: string }[]>([]);
const chosen = reactive<Record<string, ContentVersion>>({});
const versionFor = ref<SearchHit | null>(null);
const versionList = ref<ContentVersion[]>([]);
const versionLoading = ref(false);
const detail = ref<SearchHit | null>(null);
let searchTimer = 0;
let searchToken = 0;

const rowHeight = computed(() => (settings.ui.mods.compact ? 64 : 84));
const sourceOptions = computed(() => [
  { value: "modrinth", label: "Modrinth" },
  { value: "curseforge", label: "CurseForge", disabled: !app.info?.curseforgeConfigured, hint: app.info?.curseforgeConfigured ? "" : "Unavailable" },
]);
const sortOptions = [
  { value: "relevance", label: "Relevance" },
  { value: "downloads", label: "Downloads" },
  { value: "updated", label: "Updated" },
  { value: "newest", label: "Newest" },
];
const categoryOptions = computed(() => [{ value: "", label: "All categories" }, ...categories.value.map((c) => ({ value: c.id, label: c.name }))]);
const note = computed(() => props.notes[source.value] ?? "");

async function search(reset = true) {
  const token = ++searchToken;
  if (note.value) {
    hits.value = [];
    total.value = 0;
    return;
  }
  searching.value = true;
  try {
    const result = await api.search({
      source: source.value,
      kind: props.kind,
      query: query.value,
      minecraft: props.minecraft,
      loader: props.loader,
      category: category.value,
      sort: sort.value,
      offset: reset ? 0 : hits.value.length,
      limit: 20,
    });
    if (token !== searchToken) return;
    hits.value = reset ? result.hits : [...hits.value, ...result.hits.filter((h) => !hits.value.some((x) => x.id === h.id))];
    total.value = result.total;
  } catch (e) {
    if (token === searchToken) notify.error("Search failed", errorText(e));
  } finally {
    if (token === searchToken) searching.value = false;
  }
}

function more() {
  if (!searching.value && hits.value.length < total.value) search(false);
}

async function loadCategories() {
  try {
    categories.value = note.value ? [] : await api.categories(source.value, props.kind);
  } catch {
    categories.value = [];
  }
  if (!categories.value.some((c) => c.id === category.value)) category.value = "";
}

function add(hit: SearchHit) {
  const version = chosen[hit.id] ?? null;
  delete chosen[hit.id];
  emit("install", hit, version);
}

async function chooseVersion(hit: SearchHit) {
  versionFor.value = hit;
  versionList.value = [];
  versionLoading.value = true;
  try {
    versionList.value = await api.contentVersions(hit.source, hit.id, props.kind, props.minecraft, props.loader);
    if (!versionList.value.length && (props.kind === "world" || props.kind === "plugin")) versionList.value = await api.contentVersions(hit.source, hit.id, props.kind, "", props.loader);
  } catch (e) {
    notify.error("Could not load versions", errorText(e));
  } finally {
    versionLoading.value = false;
  }
}

function pickVersion(v: ContentVersion) {
  if (versionFor.value) chosen[versionFor.value.id] = v;
  versionFor.value = null;
}

function isInstalled(hit: SearchHit) {
  const s = props.installed.get(hit.id);
  return !!s && (!chosen[hit.id] || chosen[hit.id].id === s.versionId);
}

function versionLabel(hit: SearchHit) {
  if (chosen[hit.id]) return `v${chosen[hit.id].versionNumber}`;
  const s = props.installed.get(hit.id);
  return s ? `✓ ${s.version || "Ver"}` : "+ Ver";
}

function installLabel(hit: SearchHit) {
  return props.installed.has(hit.id) ? "Switch" : props.addLabel;
}

const curseSection: Partial<Record<ContentKind, string>> = { datapack: "data-packs", world: "worlds", plugin: "bukkit-plugins", mod: "mc-mods", servermod: "mc-mods", resourcepack: "texture-packs", shader: "shaders" };

function projectUrl(hit: SearchHit) {
  return hit.source === "curseforge" ? `https://www.curseforge.com/minecraft/${curseSection[props.kind] ?? "mc-mods"}/${hit.slug}` : `https://modrinth.com/${props.kind === "servermod" ? "mod" : props.kind}/${hit.slug}`;
}

function hitMenu(hit: SearchHit): MenuItem[] {
  return [
    { label: "Open page", run: () => openUrl(projectUrl(hit)) },
    { label: "Copy link", run: () => navigator.clipboard.writeText(projectUrl(hit)).catch(() => {}) },
  ];
}

watch([query, category, sort, source], () => {
  window.clearTimeout(searchTimer);
  searchTimer = window.setTimeout(() => search(true), 300);
});

watch(source, loadCategories);

onMounted(() => {
  search(true);
  loadCategories();
});
</script>

<template>
  <div class="browser">
    <div class="toolbar">
      <slot name="back" />
      <input v-model="query" class="field pill grow" :placeholder="placeholder" />
      <Dropdown v-model="category" :options="categoryOptions" class="w140" searchable />
      <Dropdown v-model="sort" :options="sortOptions" class="w110" />
      <Dropdown v-model="source" :options="sourceOptions" class="w120" />
    </div>
    <div class="filters">
      <span>Minecraft {{ minecraft }} · {{ formatCount(total) }} found</span>
      <slot name="filters" />
    </div>
    <div v-if="note" class="empty">{{ note }}</div>
    <VirtualList v-else-if="hits.length" class="results" :items="hits" :item-height="rowHeight" :gap="6" :key-of="(h) => h.id" @end="more">
      <template #default="{ item }">
        <ModItem
          :icon="item.iconUrl"
          :title="item.title"
          :subtitle="item.author ? `by ${item.author}` : ''"
          :description="settings.ui.mods.descriptions ? item.description : ''"
          :compact="settings.ui.mods.compact"
          :chips="[...(item.downloads ? [`↓ ${formatCount(item.downloads)}`] : []), ...(chosen[item.id] ? [`Ver ${chosen[item.id].versionNumber}`] : []), ...item.categories.slice(0, 3)]"
          :install-label="installLabel(item)"
          :busy="busy[item.id]"
          :installed="isInstalled(item)"
          :version-label="versionLabel(item)"
          :version-done="!chosen[item.id] && installed.has(item.id)"
          :menu="hitMenu(item)"
          @install="add(item)"
          @version="chooseVersion(item)"
          @open="detail = item"
          @more="detail = item"
          @all="detail = item"
        />
      </template>
      <template #footer>
        <div v-if="searching" class="empty"><span class="spinner" /></div>
      </template>
    </VirtualList>
    <div v-else-if="searching" class="empty"><span class="spinner" /></div>
    <div v-else class="empty">Nothing found for Minecraft {{ minecraft }}.</div>

    <Modal v-if="versionFor" :title="versionFor.title" :width="520" @close="versionFor = null">
      <div class="versions scroll">
        <button v-for="v in versionList" :key="v.id" class="version" :class="{ on: chosen[versionFor.id]?.id === v.id }" @click="pickVersion(v)">
          <div class="grow">
            <div class="ellipsis"><b>{{ v.versionNumber }}</b> <span class="muted">{{ v.name !== v.versionNumber ? v.name : "" }}</span></div>
            <div class="vsub ellipsis">{{ v.gameVersions.slice(0, 6).join(", ") }}{{ v.gameVersions.length > 6 ? "…" : "" }}</div>
          </div>
          <span v-if="installed.get(versionFor.id)?.versionId === v.id" class="tag ok">Installed</span>
          <span v-else-if="chosen[versionFor.id]?.id === v.id" class="tag">Selected</span>
          <span v-if="v.channel !== 'release'" class="src">{{ v.channel }}</span>
          <span class="vdate">{{ v.date.slice(0, 10) }}</span>
        </button>
        <div v-if="versionLoading" class="empty"><span class="spinner" /></div>
        <div v-else-if="!versionList.length" class="empty">No versions for Minecraft {{ minecraft }}.</div>
      </div>
    </Modal>

    <ModDetails
      v-if="detail"
      :key="detail.source + detail.id"
      :source="detail.source"
      :project-id="detail.id"
      :title="detail.title"
      :icon-url="detail.iconUrl"
      :author="detail.author"
      :summary="detail.description"
      :page-url="projectUrl(detail)"
      :action="{ label: installLabel(detail), busy: busy[detail.id], disabled: false, done: isInstalled(detail) }"
      @action="detail && add(detail)"
      @close="detail = null"
    />
  </div>
</template>

<style scoped>
.browser {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: calc(12px * var(--text-scale, 1));
}

.w140 {
  width: 140px;
}

.w110 {
  width: 110px;
}

.w120 {
  width: 120px;
}

.filters {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: calc(11px * var(--text-scale, 1));
  color: var(--text-faint);
}

.results {
  flex: 1;
  min-height: 0;
  padding-top: 3px;
}

.versions {
  padding: 0 16px 16px;
  max-height: 60vh;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.version {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  text-align: left;
  border-radius: var(--r-row);
  background: var(--panel);
  font-size: calc(12px * var(--text-scale, 1));
  transition: background var(--t-fast);
}

.version:hover {
  background: var(--chip-hover);
}

.version.on {
  background: var(--accent-bg-hover);
}

.vsub {
  font-size: calc(10px * var(--text-scale, 1));
  color: var(--text-dim);
  margin-top: 2px;
}

.tag {
  font-size: calc(10px * var(--text-scale, 1));
  padding: 2px 7px;
  border-radius: 10px;
  background: var(--panel-3);
  color: var(--text-dim);
  flex: none;
}

.tag.ok {
  color: var(--accent);
  background: var(--accent-bg);
}

.src {
  font-size: calc(9px * var(--text-scale, 1));
  text-transform: uppercase;
  letter-spacing: 0.05em;
  padding: 2px 6px;
  border-radius: 10px;
  background: var(--panel-3);
  color: var(--text-faint);
  flex: none;
}

.vdate {
  font-size: calc(10px * var(--text-scale, 1));
  color: var(--text-faint);
  flex: none;
}

.empty {
  flex: 1;
  display: grid;
  place-items: center;
  color: var(--text-dim);
  font-size: calc(12px * var(--text-scale, 1));
  text-align: center;
  padding: 0 20px;
}
</style>
