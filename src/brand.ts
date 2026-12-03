import vanilla from "./assets/loaders/vanilla.png";
import fabric from "./assets/loaders/fabric.png";
import forge from "./assets/loaders/forge.png";
import neoforge from "./assets/loaders/neoforge.png";
import quilt from "./assets/loaders/quilt.png";
import liteloader from "./assets/loaders/liteloader.svg";
import horizon from "./assets/loaders/horizon.png";
import paper from "./assets/loaders/paper.png";
import folia from "./assets/loaders/folia.png";
import purpur from "./assets/loaders/purpur.png";
import spigot from "./assets/loaders/spigot.png";
import bukkit from "./assets/loaders/bukkit.svg";
import modrinth from "./assets/platforms/modrinth.png";
import curseforge from "./assets/platforms/curseforge.svg";
import ftb from "./assets/platforms/ftb.png";
import atlauncher from "./assets/platforms/atlauncher.png";
import technic from "./assets/platforms/technic.png";
import legacyftb from "./assets/platforms/legacyftb.png";
import type { Loader, ServerSoftware } from "./api";

export const loaderIcons: Record<Loader, string> = { vanilla, fabric, forge, neoforge, quilt, liteloader, horizon };

export const softwareIcons: Record<ServerSoftware, string> = { vanilla, fabric, forge, neoforge, quilt, paper, folia, purpur, spigot, bukkit };

export const platformIcons: Record<string, string> = { modrinth, curseforge, ftb, atlauncher, technic, legacyftb };

export const platformNames: Record<string, string> = {
  modrinth: "Modrinth",
  curseforge: "CurseForge",
  ftb: "FTB",
  atlauncher: "ATLauncher",
  technic: "Technic",
  legacyftb: "Legacy FTB",
};
