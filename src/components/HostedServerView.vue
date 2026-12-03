<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from "vue";
import ContentBrowser from "./ContentBrowser.vue";
import Dropdown from "./Dropdown.vue";
import Modal from "./Modal.vue";
import Toggle from "./Toggle.vue";
import {
  api,
  errorText,
  formatBytes,
  softwareInfo,
  type ContentVersion,
  type HostedServer,
  type ServerSoftware,
  type SoftwareVersion,
  type PlayerAction,
  type SearchHit,
  type ServerFile,
  type ServerPlayer,
  type ServerPlugin,
  type ServerWorld,
  type World,
} from "../api";
import { softwareIcons } from "../brand";
import { useApp } from "../stores/app";
import { useNotify } from "../stores/notify";

const props = defineProps<{ server: HostedServer; logs: string[]; lan: string }>();
const emit = defineEmits<{ back: []; start: []; stop: []; updated: [server: HostedServer]; deleted: [] }>();
const app = useApp();
const notify = useNotify();

type Tab = "console" | "players" | "world" | "plugins" | "loader" | "files" | "config" | "settings";
const software = computed(() => softwareInfo.find((s) => s.id === props.server.software) ?? softwareInfo[0]);
const contentKind = computed(() => (software.value.content === "mods" ? "servermod" : "plugin"));
const contentWord = computed(() => (software.value.content === "mods" ? "mod" : "plugin"));
const tabs = computed<[Tab, string][]>(() => [
  ["console", "Console"],
  ["players", "Players"],
  ["world", "World"],
  ["plugins", software.value.content === "mods" ? "Mods" : "Plugins"],
  ["loader", "Loader"],
  ["files", "Files"],
  ["config", "Config"],
  ["settings", "Settings"],
]);
const tab = ref<Tab>("console");

function pickTab(id: Tab) {
  if (id === "plugins" && !software.value.content) return;
  tab.value = id;
}
const stopped = computed(() => props.server.state === "stopped");
const running = computed(() => props.server.state === "running");
const progress = computed(() => app.progress[`server:${props.server.id}`] ?? app.progress[`server-content:${props.server.id}`]);
const stateLabels: Record<HostedServer["state"], string> = { stopped: "Stopped", preparing: "Downloading", starting: "Starting", running: "Online", stopping: "Stopping" };

const commandLine = ref("");
const consoleEl = ref<HTMLElement | null>(null);

async function send(line = commandLine.value) {
  if (!line.trim()) return;
  if (line === commandLine.value) commandLine.value = "";
  try {
    await api.hostedCommand(props.server.id, line);
  } catch (e) {
    notify.error("Command failed", errorText(e));
  }
}

function scrollConsole() {
  nextTick(() => {
    if (consoleEl.value) consoleEl.value.scrollTop = consoleEl.value.scrollHeight;
  });
}

const players = ref<ServerPlayer[]>([]);
const newPlayer = ref("");
const playerBusy = ref("");
let playerTimer = 0;

async function loadPlayers() {
  players.value = await api.hostedPlayers(props.server.id).catch(() => []);
}

async function act(action: PlayerAction, name: string) {
  playerBusy.value = `${action}:${name}`;
  try {
    await api.hostedPlayerAction(props.server.id, action, name);
    const done: Record<PlayerAction, string> = { op: "is now an operator", deop: "is no longer an operator", ban: "was banned", pardon: "was unbanned", kick: "was kicked", whitelist: "was added to the whitelist", unwhitelist: "was removed from the whitelist" };
    notify.success(name, done[action]);
    window.setTimeout(loadPlayers, running.value ? 600 : 0);
  } catch (e) {
    notify.error(`Could not ${action} ${name}`, errorText(e));
  } finally {
    playerBusy.value = "";
  }
}

const worlds = ref<ServerWorld[]>([]);
const worldMode = ref<"list" | "browse">("list");
const worldBusy = reactive<Record<string, boolean>>({});
const worldAdded = ref(new Map<string, { versionId: string; version: string }>());
const copyOpen = ref(false);
const copyInstance = ref("");
const copyWorlds = ref<World[]>([]);
const copyWorld = ref("");
const pendingWorldDelete = ref("");
const worldNotes = { modrinth: "Modrinth does not host worlds. Switch the source to CurseForge to browse maps." };
const instanceOptions = computed(() => app.instances.filter((i) => i.loader !== "horizon").map((i) => ({ value: i.id, label: i.name, hint: i.minecraft })));

async function loadWorlds() {
  worlds.value = await api.hostedWorlds(props.server.id).catch(() => []);
}

async function useWorld(folder: string) {
  try {
    await api.setHostedWorld(props.server.id, folder);
    notify.success("World changed", `${folder} loads the next time the server starts.`);
    loadWorlds();
  } catch (e) {
    notify.error("Could not change world", errorText(e));
  }
}

async function removeWorld(folder: string) {
  if (pendingWorldDelete.value !== folder) {
    pendingWorldDelete.value = folder;
    window.setTimeout(() => pendingWorldDelete.value === folder && (pendingWorldDelete.value = ""), 3500);
    return;
  }
  pendingWorldDelete.value = "";
  try {
    await api.deleteHostedWorld(props.server.id, folder);
    loadWorlds();
  } catch (e) {
    notify.error("Could not delete world", errorText(e));
  }
}

async function downloadWorld(hit: SearchHit, version: ContentVersion | null) {
  worldBusy[hit.id] = true;
  try {
    const folder = await api.downloadHostedWorld(props.server.id, hit.source, hit.id, version?.id ?? null);
    worldAdded.value = new Map(worldAdded.value).set(hit.id, { versionId: version?.id ?? "", version: version?.versionNumber ?? "" });
    notify.success("World added", `${hit.title} is now the server world (${folder}).`);
    worldMode.value = "list";
    loadWorlds();
  } catch (e) {
    notify.error(`Could not add ${hit.title}`, errorText(e));
  } finally {
    worldBusy[hit.id] = false;
  }
}

watch(copyInstance, async (id) => {
  copyWorlds.value = id ? await api.worlds(id).catch(() => []) : [];
  copyWorld.value = copyWorlds.value[0]?.folder ?? "";
});

async function copyFromInstance() {
  try {
    const folder = await api.importHostedWorld(props.server.id, copyInstance.value, copyWorld.value);
    copyOpen.value = false;
    notify.success("World copied", `${folder} is now the server world.`);
    loadWorlds();
  } catch (e) {
    notify.error("Could not copy world", errorText(e));
  }
}

const plugins = ref<ServerPlugin[]>([]);
const pluginMode = ref<"list" | "browse">("list");
const pluginBusy = reactive<Record<string, boolean>>({});
const pendingPluginRemove = ref("");
const pluginInstalled = computed(() => new Map(plugins.value.filter((p) => p.projectId).map((p) => [p.projectId, { versionId: p.versionId, version: p.version }])));

async function loadPlugins() {
  plugins.value = await api.hostedPlugins(props.server.id).catch(() => []);
}

async function addPlugin(hit: SearchHit, version: ContentVersion | null) {
  pluginBusy[hit.id] = true;
  try {
    const title = await api.addHostedPlugin(props.server.id, hit.source, hit.id, version?.id ?? null);
    notify.success(software.value.content === "mods" ? "Mod added" : "Plugin added", `${title} loads the next time the server starts.`);
    loadPlugins();
  } catch (e) {
    notify.error(`Could not add ${hit.title}`, errorText(e));
  } finally {
    pluginBusy[hit.id] = false;
  }
}

async function togglePlugin(p: ServerPlugin, enabled: boolean) {
  try {
    await api.toggleHostedPlugin(props.server.id, p.file, enabled);
    loadPlugins();
  } catch (e) {
    notify.error(`Could not change ${contentWord.value}`, errorText(e));
  }
}

async function removePlugin(p: ServerPlugin) {
  if (pendingPluginRemove.value !== p.file) {
    pendingPluginRemove.value = p.file;
    window.setTimeout(() => pendingPluginRemove.value === p.file && (pendingPluginRemove.value = ""), 3500);
    return;
  }
  pendingPluginRemove.value = "";
  try {
    await api.removeHostedPlugin(props.server.id, p.file);
    loadPlugins();
  } catch (e) {
    notify.error(`Could not remove ${contentWord.value}`, errorText(e));
  }
}

const path = ref("");
const files = ref<ServerFile[]>([]);
const crumbs = computed(() => (path.value ? path.value.split("/") : []));
const pendingFileDelete = ref("");
const editing = ref<{ path: string; content: string; original: string } | null>(null);
const saving = ref(false);

async function loadFiles() {
  try {
    files.value = await api.hostedFiles(props.server.id, path.value);
  } catch (e) {
    notify.error("Could not read files", errorText(e));
  }
}

function openEntry(f: ServerFile) {
  if (f.dir) {
    path.value = f.path;
    loadFiles();
  } else if (f.text) {
    edit(f.path);
  }
}

function goTo(index: number) {
  path.value = crumbs.value.slice(0, index).join("/");
  loadFiles();
}

async function edit(file: string) {
  try {
    const content = await api.readHostedFile(props.server.id, file);
    editing.value = { path: file, content, original: content };
  } catch (e) {
    notify.error(`Could not open ${file}`, errorText(e));
  }
}

async function saveEdit() {
  if (!editing.value) return;
  saving.value = true;
  try {
    if (editing.value.path.endsWith(".json")) JSON.parse(editing.value.content);
    await api.writeHostedFile(props.server.id, editing.value.path, editing.value.content);
    notify.success("Saved", running.value ? `${editing.value.path}. Restart the server to apply it.` : editing.value.path);
    if (editing.value.path === "server.properties") loadProps();
    editing.value = null;
  } catch (e) {
    notify.error("Could not save", e instanceof SyntaxError ? `This is not valid JSON: ${e.message}` : errorText(e));
  } finally {
    saving.value = false;
  }
}

async function removeFile(f: ServerFile) {
  if (pendingFileDelete.value !== f.path) {
    pendingFileDelete.value = f.path;
    window.setTimeout(() => pendingFileDelete.value === f.path && (pendingFileDelete.value = ""), 3500);
    return;
  }
  pendingFileDelete.value = "";
  try {
    await api.deleteHostedFile(props.server.id, f.path);
    loadFiles();
  } catch (e) {
    notify.error(`Could not delete ${f.name}`, errorText(e));
  }
}

const props_ = ref<[string, string][]>([]);
const propsDirty = ref(false);
const newKey = ref("");
const configFiles = ["server.properties", "bukkit.yml", "spigot.yml", "config/paper-global.yml", "config/paper-world-defaults.yml", "ops.json", "whitelist.json", "banned-players.json", "banned-ips.json", "eula.txt"];
const toggles: [string, string][] = [
  ["pvp", "PvP"],
  ["online-mode", "Online mode (only paid accounts)"],
  ["white-list", "Whitelist"],
  ["allow-flight", "Allow flight"],
  ["hardcore", "Hardcore"],
  ["enable-command-block", "Command blocks"],
  ["spawn-monsters", "Spawn monsters"],
];
const numbers: [string, string][] = [
  ["max-players", "Max players"],
  ["view-distance", "View distance"],
  ["simulation-distance", "Simulation distance"],
  ["spawn-protection", "Spawn protection"],
];

function prop(key: string) {
  return props_.value.find(([k]) => k === key)?.[1] ?? "";
}

function setProp(key: string, value: string) {
  const entry = props_.value.find(([k]) => k === key);
  if (entry) entry[1] = value;
  else props_.value.push([key, value]);
  propsDirty.value = true;
}

function addProp() {
  const key = newKey.value.trim();
  if (!key || props_.value.some(([k]) => k === key)) return;
  props_.value.push([key, ""]);
  newKey.value = "";
  propsDirty.value = true;
}

const existingConfigs = ref<string[]>([]);

async function loadProps() {
  props_.value = await api.hostedProperties(props.server.id).catch(() => []);
  propsDirty.value = false;
  const [root, config] = await Promise.all([api.hostedFiles(props.server.id, "").catch(() => []), api.hostedFiles(props.server.id, "config").catch(() => [])]);
  const present = new Set([...root, ...config].map((f) => f.path));
  existingConfigs.value = configFiles.filter((f) => present.has(f));
}

async function saveProps() {
  try {
    emit("updated", await api.saveHostedProperties(props.server.id, props_.value));
    propsDirty.value = false;
    notify.success("Config saved", running.value ? "Restart the server to apply the changes." : "The changes apply when the server starts.");
  } catch (e) {
    notify.error("Could not save config", errorText(e));
  }
}

const settings = reactive({ name: "", memory: 2048, port: 25565 });
const pendingDelete = ref(false);

function resetSettings() {
  Object.assign(settings, { name: props.server.name, memory: props.server.memory, port: props.server.port });
}

async function saveSettings() {
  try {
    const updated = await api.updateHosted(props.server.id, { name: settings.name, memory: settings.memory, port: settings.port });
    emit("updated", updated);
    notify.success("Settings saved", updated.name);
  } catch (e) {
    notify.error("Could not save settings", errorText(e));
  }
}

type Preset = "stable" | "latest" | "custom";
const install = reactive({ open: false, software: "vanilla" as ServerSoftware, preset: "stable" as Preset, custom: "", clean: false, state: "idle" as "idle" | "loading" | "busy" | "done", error: "", installed: "" });
const installVersions = ref<SoftwareVersion[]>([]);
const installName = computed(() => softwareInfo.find((s) => s.id === install.software)?.name ?? "");
const modFamily = (id: string) => (id === "fabric" || id === "quilt" ? "fabric" : id === "forge" || id === "neoforge" ? id : "");
const movesMods = computed(() => !install.clean && !!modFamily(props.server.software) && modFamily(props.server.software) !== modFamily(install.software));
const numbered = computed(() => ["paper", "folia", "purpur"].includes(install.software));
const versionLabel = (v: string) => (numbered.value ? `Build ${v}` : v);
const versionOptions = computed(() => installVersions.value.map((v) => ({ value: v.version, label: versionLabel(v.version), hint: v.stable ? "stable" : "beta" })));
const chosenVersion = computed(() => {
  const list = installVersions.value;
  if (install.preset === "custom") return install.custom;
  if (install.preset === "latest") return list[0]?.version ?? "";
  return (list.find((v) => v.stable) ?? list[0])?.version ?? "";
});
const installFill = computed(() => Math.round((progress.value?.fraction ?? 0) * 100));
const groups: [string, ServerSoftware[]][] = [
  ["Vanilla", ["vanilla"]],
  ["Plugin servers", ["paper", "purpur", "folia", "spigot", "bukkit"]],
  ["Mod loaders", ["fabric", "quilt", "forge", "neoforge"]],
];
const infoOf = (id: ServerSoftware) => softwareInfo.find((s) => s.id === id)!;
const numberedSoftware = (id: string) => ["paper", "folia", "purpur"].includes(id);

async function openInstall(id: ServerSoftware) {
  Object.assign(install, { open: true, software: id, preset: "stable", custom: "", clean: false, state: "loading", error: "", installed: "" });
  installVersions.value = [];
  try {
    installVersions.value = await api.hostedSoftwareVersions(props.server.id, id);
    install.custom = id === props.server.software && props.server.loaderVersion ? props.server.loaderVersion : installVersions.value[0]?.version ?? "";
    install.state = "idle";
  } catch (e) {
    install.error = errorText(e);
    install.state = "idle";
  }
}

async function runInstall() {
  if (!chosenVersion.value) return;
  install.state = "busy";
  install.error = "";
  try {
    const updated = await api.installHostedSoftware(props.server.id, install.software, chosenVersion.value, install.clean);
    emit("updated", updated);
    install.installed = chosenVersion.value;
    install.state = "done";
  } catch (e) {
    install.error = errorText(e);
    install.state = "idle";
  }
}

function closeInstall() {
  if (install.state === "busy") return;
  install.open = false;
}

async function deleteServer() {
  if (!pendingDelete.value) {
    pendingDelete.value = true;
    window.setTimeout(() => (pendingDelete.value = false), 4000);
    return;
  }
  try {
    await api.deleteHosted(props.server.id);
    emit("deleted");
  } catch (e) {
    notify.error("Could not delete server", errorText(e));
  }
}

const gamemodes = ["survival", "creative", "adventure", "spectator"].map((v) => ({ value: v, label: v[0].toUpperCase() + v.slice(1) }));
const difficulties = ["peaceful", "easy", "normal", "hard"].map((v) => ({ value: v, label: v[0].toUpperCase() + v.slice(1) }));

function loadTab(t: Tab) {
  if (t === "console") scrollConsole();
  if (t === "players") loadPlayers();
  if (t === "world") loadWorlds();
  if (t === "plugins") loadPlugins();
  if (t === "files") loadFiles();
  if (t === "config") loadProps();
  if (t === "settings") resetSettings();
}

watch(tab, loadTab);
watch(
  () => props.server.software,
  () => {
    if (!software.value.content && tab.value === "plugins") tab.value = "loader";
    pluginMode.value = "list";
    if (tab.value === "plugins") loadPlugins();
  },
);
watch(
  () => props.logs.length,
  () => {
    if (tab.value === "console") scrollConsole();
    const last = props.logs[props.logs.length - 1] ?? "";
    if (tab.value === "players" && /joined the game|left the game/.test(last)) {
      window.clearTimeout(playerTimer);
      playerTimer = window.setTimeout(loadPlayers, 300);
    }
  },
);
watch(
  () => props.server.state,
  () => {
    if (tab.value === "players") loadPlayers();
  },
);

onMounted(() => loadTab(tab.value));
onUnmounted(() => window.clearTimeout(playerTimer));
</script>

<template>
  <div class="hosted">
    <header class="head panel" :class="server.state">
      <button class="btn" @click="emit('back')">‹ Servers</button>
      <span class="state-dot" />
      <div class="grow info">
        <div class="name ellipsis">{{ server.name }}</div>
        <div class="sub">
          {{ stateLabels[server.state] }} · {{ software.name }}{{ server.loaderVersion && server.software !== "vanilla" ? ` ${numberedSoftware(server.software) ? "#" : ""}${server.loaderVersion}` : "" }} · Minecraft {{ server.minecraft }}
          <template v-if="progress && server.state === 'preparing'"> · {{ progress.phase }} {{ Math.round(progress.fraction * 100) }}%</template>
          <template v-if="running"> · <span class="selectable">localhost:{{ server.port }}</span><template v-if="lan"> · LAN <span class="selectable">{{ lan }}:{{ server.port }}</span></template></template>
        </div>
      </div>
      <button class="btn" @click="api.openHostedFolder(server.id)">Folder</button>
      <button v-if="stopped" class="btn primary" @click="emit('start')">Start</button>
      <button v-else class="btn danger" :disabled="server.state === 'preparing' || server.state === 'stopping'" @click="emit('stop')">
        <span v-if="!running" class="spinner" />
        {{ server.state === "stopping" ? "Stopping" : "Stop" }}
      </button>
    </header>

    <nav class="tabs">
      <button
        v-for="[id, label] in tabs"
        :key="id"
        class="tab"
        :class="{ on: tab === id, off: id === 'plugins' && !software.content }"
        :aria-disabled="id === 'plugins' && !software.content"
        :data-tip="id === 'plugins' && !software.content ? 'This server\'s loader isn\'t supported' : null"
        @click="pickTab(id)"
      >
        {{ label }}
      </button>
    </nav>

    <section class="body">
      <template v-if="tab === 'console'">
        <div ref="consoleEl" class="console-log scroll selectable">
          <div v-for="(line, i) in logs" :key="i">{{ line }}</div>
          <div v-if="!logs.length" class="muted">No output yet. Press Start to boot the server.</div>
        </div>
        <form class="console-input" @submit.prevent="send()">
          <input v-model="commandLine" class="field grow" :disabled="!running" placeholder="Type a command, like say Hello or time set day" />
          <button class="btn" :disabled="!running || !commandLine.trim()">Send</button>
        </form>
        <div class="quick">
          <button v-for="c in ['list', 'save-all', 'time set day', 'weather clear', 'difficulty normal']" :key="c" class="chip" :disabled="!running" @click="send(c)">{{ c }}</button>
        </div>
      </template>

      <template v-else-if="tab === 'players'">
        <form class="row" @submit.prevent="newPlayer.trim() && act('op', newPlayer.trim())">
          <input v-model="newPlayer" class="field grow" maxlength="16" placeholder="Player name" />
          <button type="button" class="btn" :disabled="!newPlayer.trim()" @click="act('whitelist', newPlayer.trim())">Whitelist</button>
          <button class="btn" :disabled="!newPlayer.trim()">Make operator</button>
          <button type="button" class="btn" @click="loadPlayers">Refresh</button>
        </form>
        <div class="note">{{ running ? "Changes apply right away." : "The server is stopped. OP, ban and whitelist edits are saved to its files; kick works while it runs." }}</div>
        <div v-if="players.length" class="list scroll">
          <div v-for="p in players" :key="p.name" class="item">
            <span class="avatar" :class="{ on: p.online }">{{ p.name.charAt(0).toUpperCase() }}</span>
            <div class="grow text">
              <div class="title ellipsis">{{ p.name }}</div>
              <div class="badges">
                <span v-if="p.online" class="badge ok">Online</span>
                <span v-else class="badge">Offline</span>
                <span v-if="p.op" class="badge op">Operator</span>
                <span v-if="p.banned" class="badge bad">Banned</span>
                <span v-if="p.whitelisted" class="badge">Whitelisted</span>
              </div>
            </div>
            <button class="btn small" :disabled="!!playerBusy" @click="act(p.op ? 'deop' : 'op', p.name)">{{ p.op ? "Deop" : "OP" }}</button>
            <button class="btn small" :disabled="!!playerBusy" @click="act(p.banned ? 'pardon' : 'ban', p.name)">{{ p.banned ? "Unban" : "Ban" }}</button>
            <button v-if="p.online" class="btn small danger" :disabled="!!playerBusy" @click="act('kick', p.name)">Kick</button>
          </div>
        </div>
        <div v-else class="empty">No players yet. Players who join show up here, even after they leave.</div>
      </template>

      <template v-else-if="tab === 'world'">
        <ContentBrowser v-if="worldMode === 'browse'" kind="world" :minecraft="server.minecraft" :installed="worldAdded" :busy="worldBusy" :notes="worldNotes" add-label="+ Use" placeholder="Search worlds and maps.." @install="downloadWorld">
          <template #back><button class="btn" @click="worldMode = 'list'">‹ Worlds</button></template>
        </ContentBrowser>
        <template v-else>
          <div class="row">
            <span class="muted grow">The server loads the world marked active. {{ stopped ? "" : "Stop the server to switch worlds." }}</span>
            <button class="btn primary" :disabled="!stopped" @click="worldMode = 'browse'">+ Browse maps</button>
            <button class="btn" :disabled="!stopped" @click="copyOpen = true">Copy from instance</button>
          </div>
          <div class="list scroll">
            <div v-for="w in worlds" :key="w.folder" class="item">
              <span class="avatar square">{{ w.folder.charAt(0).toUpperCase() }}</span>
              <div class="grow text">
                <div class="title ellipsis">{{ w.folder }}</div>
                <div class="badges">
                  <span v-if="w.active" class="badge ok">Active</span>
                  <span class="badge">{{ w.size ? formatBytes(w.size) : "Not generated yet" }}</span>
                </div>
              </div>
              <button v-if="!w.active" class="btn small" :disabled="!stopped" @click="useWorld(w.folder)">Use</button>
              <button v-if="!w.active" class="btn small danger" :disabled="!stopped" @click="removeWorld(w.folder)">{{ pendingWorldDelete === w.folder ? "Delete?" : "Delete" }}</button>
            </div>
          </div>
        </template>
      </template>

      <template v-else-if="tab === 'plugins'">
        <ContentBrowser
          v-if="pluginMode === 'browse'"
          :key="server.software"
          :kind="contentKind"
          :minecraft="server.minecraft"
          :loader="server.software"
          :installed="pluginInstalled"
          :busy="pluginBusy"
          :placeholder="software.content === 'mods' ? 'Search server mods..' : 'Search plugins..'"
          @install="addPlugin"
        >
          <template #back>
            <button class="btn" @click="pluginMode = 'list'; loadPlugins()">{{ software.content === "mods" ? "‹ Mods" : "‹ Plugins" }}</button>
          </template>
        </ContentBrowser>
        <template v-else>
          <div class="row">
            <span class="muted grow">{{ plugins.length }} {{ contentWord }}{{ plugins.length === 1 ? "" : "s" }} for {{ software.name }}. Changes apply on the next start.</span>
            <button class="btn primary" @click="pluginMode = 'browse'">+ Browse</button>
            <button class="btn" @click="api.openHostedFolder(server.id)">Folder</button>
          </div>
          <div v-if="plugins.length" class="list scroll">
            <div v-for="p in plugins" :key="p.file" class="item" :class="{ off: !p.enabled }">
              <span class="avatar square">
                <img v-if="p.iconUrl" :src="p.iconUrl" alt="" />
                <template v-else>{{ p.title.charAt(0).toUpperCase() }}</template>
              </span>
              <div class="grow text">
                <div class="title ellipsis">{{ p.title }}</div>
                <div class="sub ellipsis">{{ p.version ? `${p.version} · ` : "" }}{{ p.file }} · {{ formatBytes(p.size) }}</div>
              </div>
              <span class="badge">{{ p.source }}</span>
              <Toggle :model-value="p.enabled" :label="`Enable ${p.title}`" @update:model-value="togglePlugin(p, $event)" />
              <button class="btn small danger" @click="removePlugin(p)">{{ pendingPluginRemove === p.file ? "Remove?" : "Remove" }}</button>
            </div>
          </div>
          <div v-else class="empty">{{ software.content === "mods" ? "No mods yet. Browse Modrinth and CurseForge for server mods." : "No plugins yet. Browse Modrinth and CurseForge to add some." }}</div>
        </template>
      </template>

      <template v-else-if="tab === 'loader'">
        <div class="row">
          <img :src="softwareIcons[server.software]" class="loader-now" alt="" />
          <span class="grow">
            <b>{{ software.name }}{{ server.loaderVersion && server.software !== "vanilla" ? ` ${numberedSoftware(server.software) ? "build " : ""}${server.loaderVersion}` : "" }}</b>
            <span class="muted"> · Minecraft {{ server.minecraft }}</span>
          </span>
          <span v-if="!stopped" class="muted">Stop the server to change its loader.</span>
        </div>
        <div class="loaders scroll">
          <template v-for="[label, ids] in groups" :key="label">
            <div class="group-label">{{ label }}</div>
            <div class="loader-grid">
              <div v-for="id in ids" :key="id" class="loader-card" :class="{ on: server.software === id }">
                <img :src="softwareIcons[id]" alt="" />
                <div class="grow text">
                  <div class="title">
                    {{ infoOf(id).name }}
                    <span v-if="server.software === id" class="badge ok">Installed</span>
                  </div>
                  <div class="sub">{{ infoOf(id).hint }}</div>
                </div>
                <button class="btn small" :class="{ primary: server.software !== id }" :disabled="!stopped" @click="openInstall(id)">{{ server.software === id ? "Reinstall" : "Install" }}</button>
              </div>
            </div>
          </template>
        </div>
      </template>

      <template v-else-if="tab === 'files'">
        <div class="row crumbs">
          <button class="crumb" @click="goTo(0)">{{ server.name }}</button>
          <template v-for="(c, i) in crumbs" :key="i">
            <span class="sep">/</span>
            <button class="crumb" @click="goTo(i + 1)">{{ c }}</button>
          </template>
          <span class="grow" />
          <button class="btn" @click="loadFiles">Refresh</button>
        </div>
        <div class="list scroll">
          <div v-for="f in files" :key="f.path" class="item file" :class="{ link: f.dir || f.text }" @click="openEntry(f)">
            <span class="kind">{{ f.dir ? "DIR" : (f.name.split(".").pop() || "").slice(0, 4).toUpperCase() }}</span>
            <div class="grow text">
              <div class="title ellipsis">{{ f.name }}</div>
            </div>
            <span class="muted">{{ f.dir ? "" : formatBytes(f.size) }}</span>
            <button v-if="f.text" class="btn small" @click.stop="edit(f.path)">Edit</button>
            <button class="btn small danger" :disabled="!stopped" :title="stopped ? '' : 'Stop the server to delete files'" @click.stop="removeFile(f)">{{ pendingFileDelete === f.path ? "Delete?" : "Delete" }}</button>
          </div>
          <div v-if="!files.length" class="empty">This folder is empty. Start the server once to create its files.</div>
        </div>
      </template>

      <template v-else-if="tab === 'config'">
        <div class="config scroll">
          <div class="grid">
            <label>MOTD<input class="field" :value="prop('motd')" maxlength="59" @input="setProp('motd', ($event.target as HTMLInputElement).value)" /></label>
            <label>Game mode<Dropdown :model-value="prop('gamemode') || 'survival'" :options="gamemodes" @update:model-value="setProp('gamemode', $event)" /></label>
            <label>Difficulty<Dropdown :model-value="prop('difficulty') || 'easy'" :options="difficulties" @update:model-value="setProp('difficulty', $event)" /></label>
            <label v-for="[key, label] in numbers" :key="key">{{ label }}<input class="field" type="number" min="0" :value="prop(key)" @input="setProp(key, ($event.target as HTMLInputElement).value)" /></label>
            <label>Seed<input class="field" :value="prop('level-seed')" placeholder="Random" @input="setProp('level-seed', ($event.target as HTMLInputElement).value)" /></label>
          </div>
          <div class="toggles">
            <label v-for="[key, label] in toggles" :key="key" class="toggle-row">
              <span>{{ label }}</span>
              <Toggle :model-value="prop(key) === 'true'" :label="label" @update:model-value="setProp(key, String($event))" />
            </label>
          </div>
          <details class="raw">
            <summary>All server.properties ({{ props_.length }})</summary>
            <div v-for="(entry, i) in props_" :key="entry[0]" class="raw-row">
              <span class="key ellipsis" :title="entry[0]">{{ entry[0] }}</span>
              <input class="field" :value="entry[1]" @input="(props_[i][1] = ($event.target as HTMLInputElement).value), (propsDirty = true)" />
            </div>
            <form class="raw-row" @submit.prevent="addProp">
              <input v-model="newKey" class="field" placeholder="new-property" />
              <button class="btn small">Add</button>
            </form>
          </details>
          <div class="row end">
            <span v-if="propsDirty" class="muted grow">Unsaved changes</span>
            <button class="btn" :disabled="!propsDirty" @click="loadProps">Discard</button>
            <button class="btn primary" :disabled="!propsDirty" @click="saveProps">Save config</button>
          </div>
          <label class="label">Config files</label>
          <div class="files">
            <button v-for="f in existingConfigs" :key="f" class="chip" @click="edit(f)">{{ f }}</button>
            <span v-if="!existingConfigs.length" class="note">Start the server once to create its config files.</span>
          </div>
        </div>
      </template>

      <template v-else>
        <div class="config scroll">
          <div class="grid">
            <label>Name<input v-model="settings.name" class="field" maxlength="40" /></label>
            <label>Port<input v-model.number="settings.port" class="field" type="number" min="1024" max="65535" /></label>
            <label>Memory · {{ (settings.memory / 1024).toFixed(1) }} GB<input v-model.number="settings.memory" type="range" min="1024" max="16384" step="512" /></label>
          </div>
          <div class="row end">
            <button class="btn" @click="resetSettings">Discard</button>
            <button class="btn primary" @click="saveSettings">Save settings</button>
          </div>
          <div class="danger-zone">
            <div class="grow">
              <b>Delete server</b>
              <p>The server, its worlds and its plugins are removed from this PC.</p>
            </div>
            <button class="btn danger" :disabled="!stopped" @click="deleteServer">{{ pendingDelete ? "Click again to delete" : "Delete server" }}</button>
          </div>
        </div>
      </template>
    </section>

    <Modal v-if="install.open" :title="`Install ${installName}`" :width="470" :dismissable="install.state !== 'busy'" :close-button="install.state !== 'busy'" @close="closeInstall">
      <div class="install">
        <template v-if="install.state === 'done'">
          <div class="installed">
            <img :src="softwareIcons[install.software]" alt="" />
            <b>{{ installName }} {{ versionLabel(install.installed) }} is installed</b>
            <p class="muted">Press Start to run the server with it.</p>
          </div>
          <div class="row end">
            <button class="btn primary" @click="closeInstall">Close</button>
          </div>
        </template>
        <template v-else>
          <div class="install-head">
            <img :src="softwareIcons[install.software]" alt="" />
            <div class="grow">
              <b>{{ installName }}</b>
              <div class="sub">for Minecraft {{ server.minecraft }}</div>
            </div>
          </div>
          <label class="label">Version</label>
          <div class="seg">
            <button v-for="[id, label] in [['stable', 'Stable'], ['latest', 'Latest'], ['custom', 'Custom']]" :key="id" :class="{ on: install.preset === id }" :disabled="install.state !== 'idle' || !installVersions.length" @click="install.preset = id as Preset">{{ label }}</button>
          </div>
          <Dropdown v-if="install.preset === 'custom' && installVersions.length" v-model="install.custom" :options="versionOptions" :disabled="install.state !== 'idle'" />
          <p class="muted">
            <template v-if="install.state === 'loading'">Loading versions..</template>
            <template v-else-if="chosenVersion">Installs {{ installName }} {{ versionLabel(chosenVersion) }}.</template>
          </p>
          <p v-if="install.software === 'spigot' || install.software === 'bukkit'" class="note">BuildTools compiles {{ installName }} on your PC. It downloads a Java Development Kit and Git, and takes a few minutes.</p>
          <p v-if="movesMods" class="note">The {{ software.name }} mods move to the mods-{{ modFamily(server.software) }} folder, so they stay safe. Install {{ software.name }} again to bring them back.</p>
          <label class="check">
            <input v-model="install.clean" type="checkbox" :disabled="install.state !== 'idle'" />
            <span>Clean every server file first</span>
          </label>
          <p v-if="install.clean" class="warn">Deletes the worlds, plugins, mods, configs and player lists. Only the name, port and memory stay. This cannot be undone.</p>
          <div v-if="install.state === 'busy'" class="install-progress">
            <div class="bar"><span :style="{ width: `${installFill}%` }" /></div>
            <span class="muted ellipsis">{{ progress?.phase || "Installing" }}</span>
          </div>
          <p v-if="install.error" class="error">{{ install.error }}</p>
          <div class="row end">
            <button class="btn" :disabled="install.state === 'busy'" @click="closeInstall">Cancel</button>
            <button class="btn primary" :disabled="install.state !== 'idle' || !chosenVersion" @click="runInstall">
              <span v-if="install.state === 'busy'" class="spinner" />
              {{ install.state === "busy" ? "Installing" : "Install" }}
            </button>
          </div>
        </template>
      </div>
    </Modal>

    <Modal v-if="editing" :title="editing.path" :width="760" :dismissable="!saving" @close="editing = null">
      <div class="editor">
        <textarea v-model="editing.content" class="field code" spellcheck="false" />
        <div class="row end">
          <span v-if="editing.content !== editing.original" class="muted grow">Unsaved changes</span>
          <button class="btn" @click="editing = null">Cancel</button>
          <button class="btn primary" :disabled="saving || editing.content === editing.original" @click="saveEdit">Save</button>
        </div>
      </div>
    </Modal>

    <Modal v-if="copyOpen" title="Copy a world from an instance" :width="440" @close="copyOpen = false">
      <div class="editor">
        <label class="label">Instance</label>
        <Dropdown v-model="copyInstance" :options="instanceOptions" searchable placeholder="Pick an instance" />
        <label class="label">World</label>
        <Dropdown v-model="copyWorld" :options="copyWorlds.map((w) => ({ value: w.folder, label: w.name }))" :disabled="!copyWorlds.length" :placeholder="copyInstance ? 'No worlds in this instance' : 'Pick an instance first'" />
        <div class="row end">
          <button class="btn" @click="copyOpen = false">Cancel</button>
          <button class="btn primary" :disabled="!copyWorld" @click="copyFromInstance">Copy and use</button>
        </div>
      </div>
    </Modal>
  </div>
</template>

<style scoped>
.hosted {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.head {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
}

.state-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: var(--text-ghost);
  flex: none;
}

.running .state-dot {
  background: var(--accent);
}

.preparing .state-dot,
.starting .state-dot,
.stopping .state-dot {
  background: #e0b341;
}

.info {
  min-width: 0;
}

.name {
  font-weight: 600;
  font-size: calc(14px * var(--text-scale, 1));
}

.sub {
  font-size: calc(11px * var(--text-scale, 1));
  color: var(--text-dim);
}

.tabs {
  display: flex;
  gap: 2px;
  padding: 0 2px;
}

.tab {
  padding: 6px 12px;
  border-radius: var(--r-chip);
  font-size: calc(12px * var(--text-scale, 1));
  color: var(--text-dim);
  transition: background var(--t-fast), color var(--t-fast);
}

.tab:hover {
  background: var(--chip-hover);
}

.tab.on {
  background: var(--chip-active);
  color: var(--text);
  font-weight: 600;
}

.tab.off {
  position: relative;
  opacity: 0.4;
  cursor: not-allowed;
}

.tab.off:hover {
  background: none;
  opacity: 0.55;
}

.tab[data-tip]:hover::after {
  content: attr(data-tip);
  position: absolute;
  top: calc(100% + 6px);
  left: 50%;
  transform: translateX(-50%);
  z-index: 20;
  padding: 5px 9px;
  border-radius: var(--r-chip);
  background: var(--panel-4);
  border: 1px solid var(--border);
  color: var(--text);
  font-size: calc(11px * var(--text-scale, 1));
  font-weight: 500;
  white-space: nowrap;
  box-shadow: 0 6px 18px rgba(0, 0, 0, 0.35);
  pointer-events: none;
}

.loader-now {
  width: 26px;
  height: 26px;
  border-radius: 6px;
  object-fit: contain;
}

.loaders {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.group-label {
  margin: 6px 2px 0;
  font-size: calc(10px * var(--text-scale, 1));
  font-weight: 700;
  letter-spacing: 0.08em;
  text-transform: uppercase;
  color: var(--text-faint);
}

.loader-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 6px;
}

.loader-card {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px;
  border-radius: var(--r-row);
  background: var(--panel-2);
  border: 1px solid var(--border-soft);
  transition: border-color var(--t-fast);
}

.loader-card:hover {
  border-color: var(--border);
}

.loader-card.on {
  border-color: var(--accent-border);
  background: color-mix(in srgb, var(--accent) 6%, var(--panel-2));
}

.loader-card img {
  width: 34px;
  height: 34px;
  border-radius: 8px;
  object-fit: contain;
  flex: none;
}

.loader-card .title {
  display: flex;
  align-items: center;
  gap: 6px;
}

.install {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.install-head {
  display: flex;
  align-items: center;
  gap: 12px;
}

.install-head img,
.installed img {
  width: 40px;
  height: 40px;
  border-radius: 9px;
  object-fit: contain;
}

.install .label {
  margin-bottom: -4px;
}

.install .seg {
  display: flex;
  gap: 3px;
  padding: 3px;
  background: var(--panel-3);
  border: 1px solid var(--border-soft);
  border-radius: var(--r-row);
}

.install .seg button {
  flex: 1;
  padding: 6px 12px;
  border-radius: var(--r-chip);
  font-size: calc(12px * var(--text-scale, 1));
  color: var(--text-dim);
  transition: background var(--t-med), color var(--t-fast);
}

.install .seg button:hover:not(:disabled) {
  color: var(--text);
}

.install .seg button.on {
  background: var(--accent-bg-hover);
  color: var(--accent);
  font-weight: 600;
  box-shadow: inset 0 0 0 1px var(--accent-border);
}

.install p {
  margin: 0;
}

.check {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
}

.check input {
  accent-color: var(--danger);
  width: 15px;
  height: 15px;
}

.warn,
.error {
  padding: 8px 10px;
  border-radius: var(--r-chip);
  background: var(--danger-bg);
  color: var(--danger-text);
  font-size: calc(12px * var(--text-scale, 1));
}

.install-progress {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.install-progress .bar {
  height: 6px;
  border-radius: 3px;
  background: var(--panel-3);
  overflow: hidden;
}

.install-progress .bar span {
  display: block;
  height: 100%;
  background: var(--accent-grad, var(--accent));
  transition: width var(--t-med);
}

.installed {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 18px 0 8px;
  text-align: center;
}

.installed img {
  width: 56px;
  height: 56px;
  border-radius: 12px;
}

.body {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.console-log {
  flex: 1;
  min-height: 0;
  padding: 8px 10px;
  border-radius: var(--r-row);
  background: var(--panel-4);
  font-family: ui-monospace, "Cascadia Mono", Consolas, monospace;
  font-size: calc(11px * var(--text-scale, 1));
  line-height: 1.5;
  white-space: pre-wrap;
  word-break: break-word;
}

.console-input,
.row {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: calc(12px * var(--text-scale, 1));
}

.end {
  justify-content: flex-end;
}

.quick,
.files {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.chip {
  font-size: calc(11px * var(--text-scale, 1));
  padding: 3px 9px;
  border-radius: 12px;
  border: 1px solid var(--border);
  color: var(--text-dim);
  font-family: ui-monospace, "Cascadia Mono", Consolas, monospace;
}

.chip:hover:not(:disabled) {
  color: var(--text);
  background: var(--chip-hover);
}

.note {
  font-size: calc(11px * var(--text-scale, 1));
  color: var(--text-faint);
}

.list {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 7px 10px;
  border-radius: var(--r-small);
  background: var(--panel-2);
  border: 1px solid transparent;
  font-size: calc(12px * var(--text-scale, 1));
}

.item:hover {
  border-color: var(--border-soft);
}

.item.link {
  cursor: pointer;
}

.item.off {
  opacity: 0.55;
}

.avatar {
  width: 30px;
  height: 30px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 50%;
  overflow: hidden;
  background: var(--panel-3);
  color: var(--text-dim);
  font-weight: 700;
}

.avatar.on {
  box-shadow: 0 0 0 2px var(--accent);
}

.avatar.square {
  border-radius: 6px;
}

.avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.text {
  min-width: 0;
}

.title {
  font-weight: 500;
}

.badges {
  display: flex;
  gap: 4px;
  margin-top: 2px;
}

.badge {
  font-size: calc(10px * var(--text-scale, 1));
  padding: 1px 7px;
  border-radius: 10px;
  background: var(--panel-3);
  color: var(--text-dim);
  flex: none;
}

.badge.ok {
  color: var(--accent);
  background: var(--accent-bg);
}

.badge.op {
  color: #e0b341;
}

.badge.bad {
  color: var(--danger-text);
  background: var(--danger-bg);
}

.kind {
  font-size: calc(9px * var(--text-scale, 1));
  font-weight: 700;
  letter-spacing: 0.06em;
  padding: 2px 6px;
  border-radius: 4px;
  background: var(--panel-3);
  color: var(--text-faint);
  min-width: 34px;
  text-align: center;
}

.crumbs {
  flex-wrap: wrap;
}

.crumb {
  color: var(--text-dim);
  padding: 2px 4px;
  border-radius: 4px;
}

.crumb:hover {
  color: var(--text);
  background: var(--chip-hover);
}

.sep {
  color: var(--text-faint);
}

.config {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 10px;
}

.grid label {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: calc(11px * var(--text-scale, 1));
  color: var(--text-dim);
}

.toggles {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 6px;
}

.toggle-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 7px 10px;
  border-radius: var(--r-small);
  background: var(--panel-2);
  font-size: calc(12px * var(--text-scale, 1));
}

.raw summary {
  cursor: pointer;
  font-size: calc(12px * var(--text-scale, 1));
  color: var(--text-dim);
  margin-bottom: 6px;
}

.raw-row {
  display: grid;
  grid-template-columns: 220px 1fr;
  gap: 6px;
  align-items: center;
  margin-bottom: 4px;
}

.key {
  font-family: ui-monospace, "Cascadia Mono", Consolas, monospace;
  font-size: calc(11px * var(--text-scale, 1));
  color: var(--text-dim);
}

.danger-zone {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px;
  border-radius: var(--r-row);
  border: 1px solid color-mix(in srgb, var(--danger-text) 35%, transparent);
  font-size: calc(12px * var(--text-scale, 1));
}

.danger-zone p,
.card-ish p {
  margin: 4px 0 8px;
  color: var(--text-dim);
}

.editor {
  padding: 0 16px 16px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.code {
  height: 52vh;
  resize: vertical;
  font-family: ui-monospace, "Cascadia Mono", Consolas, monospace;
  font-size: calc(12px * var(--text-scale, 1));
  line-height: 1.5;
  white-space: pre;
}

.empty {
  flex: 1;
  display: grid;
  place-items: center;
  color: var(--text-dim);
  font-size: calc(12px * var(--text-scale, 1));
  text-align: center;
  padding: 0 24px;
}

.card-ish > div {
  max-width: 420px;
}
</style>
