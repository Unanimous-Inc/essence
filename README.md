[![Essence](https://i.imgur.com/CP4SZpB.png)](https://essentialsx.net)

[<img alt="Dev Builds" src="https://img.shields.io/badge/-Download_dev_builds-D24939.svg?logo=data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAMAAACdt4HsAAAAdVBMVEVHcEz////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////qLaloAAAAJnRSTlMA/go0+C4DzJ2IHr/rlvBznq9cGClUqdEiQuR74RHcPbdqw15Ykw3WSecAAAENSURBVFjD7ZdJFoIwEERpEgUBRXCe577/EV2ahBi6dKUvf1//BbpoIEn+lsvI4QIKFuywQI9Q2vkrfA0DMvM0wO/C1RSUH9zGqSmYfiDITUEeBVEQBVHw04Jvd+J8Ygom8Fqf7e0Xy7bA8unKfbWtDkh+eOYO5RAQjNkDMIkde9lJ83fyC+gmy580v0Fv8ALYSOrgFgCtQ5pxkCztKUDDPZzDdXj05ZmCdahZQB34tiOJgFq8ALI6rCsWUs19+cORxRxnngGWDOB5tmuG6Iyi0FCedCFZISHGjqBCBZUzQoaxr0HhAmX/HeACe7ekGoyTdhZDgx6gcaagwCPoznZsIYP2PNJqmYlZqiTy4gka59N5SBiJlAAAAABJRU5ErkJggg==&style=flat-square&logoColor=white" height=32>](https://essentialsx.net/downloads.html)

[<img alt="Discord" src="https://img.shields.io/badge/-Get_help_on_Discord-7289DA.svg?logo=discord&style=flat-square&logoColor=white" height=32>](https://discord.gg/casfFyh)

[<img alt="Patreon" src="https://img.shields.io/badge/-Support_on_Patreon-F96854.svg?logo=patreon&style=flat-square&logoColor=white" height=32>](https://www.patreon.com/essentialsx)

This is a fork of Essence called Essence.

If you are using this, do **NOT** ask Essence for support.

The official upstream repository for the original Essence project is at https://github.com/Essence/Essence.


## Why use Essence?

Essence is a continuation of the Essence plugin suite, updated to support modern Minecraft and Spigot versions.

It provides countless new features, performance enhancements and fixes that are not available in the original
Essence or Spigot-Essence. [For more details, see the wiki.](https://essentialsx.net/wiki/Improvements.html)

If you're coming from the original Essence plugin, Essence is a drop-in replacement for Essence. It does,
however, have some new requirements:

* **Essence requires CraftBukkit, Spigot or Paper to run.** Other server software may work, but these are not tested
  by the team and we may not be able to help with any issues that occur.
* **Essence currently supports Minecraft versions 1.8.8, 1.9.4, 1.10.2, 1.11.2, 1.12.2, 1.13.2, 1.14.4, 1.15.2, 
  1.16.5, 1.17.1, 1.18.2, 1.19.4, 1.20.6, 1.21.11, 26.1.2, 26.2, and 26.3.**
* **Essence currently requires Java 8 or higher.** We recommend using the latest Java version supported by your
  server software.
* **Essence requires [Vault](http://dev.bukkit.org/bukkit-plugins/vault/) to enable using chat prefix/suffixes and
  group support from supported permissions plugins.**
  - **We recommend using [LuckPerms](https://luckperms.net) for permissions and groups.**
  - If you have an unsupported permissions plugin but still want to use wildcards, **enable `use-bukkit-permissions` in
    the configuration.** Otherwise, the plugin will fall back to config-based permissions.


## Support

Need help with using Essence? Join the [MOSS Discord community](https://discord.gg/casfFyh) to ask for help and discuss Essence.

If you need to report a bug or want to suggest a new feature, you can [open an issue on GitHub](https://github.com/Essence/Essence/issues/new/choose).


## Building

To build Essence, you need JDK 8 or higher installed on your system.

Clone this repository, then run the following command:

* On Linux or macOS: `./gradlew build`
* On Windows: `gradlew build`

You can then find builds of Essence modules in the `jars/` directory.

### Running a test server

You can also run a test server from your development environment using the following command:

* On Linux or macOS: `./gradlew build :runServer`
* On Windows: `gradlew build :runServer`

Note the `:` - without it, you will run several servers at once, which will likely crash Gradle.


## Using Essence in your plugin

Do you want to integrate with Essence in your plugin? You can build your plugin against the **Essence API**,
available from the Essence Maven repo.

Releases are hosted on the Maven repo at `https://repo.essentialsx.net/releases/`, while snapshots (including dev
builds) are hosted at `https://repo.essentialsx.net/snapshots/`.

To add Essence to your build system, you should use the following artifacts:

| Type           | Group ID          | Artifact ID   | Version           |
|:---------------|:------------------|:--------------|:------------------|
| Latest release | `dev.essence` | `Essence` | `2.22.0`          |
| Snapshots      | `dev.essence` | `Essence` | `2.22.1-SNAPSHOT` |
| Older releases | `dev.essence.legacy`        | `Essence` | `2.18.2`          |

Note: until version `2.18.2`, Essence used the `dev.essence.legacy` group ID.  
From `2.19.0` onwards, Essence uses the `dev.essence` group ID.  
When updating your plugin, make sure you use the correct group ID.

You can find more information, including Maven and Gradle examples, at the
[wiki](https://essentialsx.net/wiki/Common-Issues.html#how-do-i-add-essentialsx-as-a-dependency).

## Support the Essence project

Want to help improve Essence? There are several ways you can support and contribute to the project.

### Donate to Essence

Donations allow us to cover the costs of our infrastructure, and also enable us to keep updating Essence with new
features and for new Minecraft versions.

You can support us with a one-off or monthly donation via [GitHub Sponsors](https://github.com/sponsors/Essence),
and you'll get a badge on GitHub for supporting the project through this.

Alternatively, you can also donate monthly to the Essence project on [Patreon](https://www.patreon.com/essentialsx/),
or you can make a one-off donation on our [Ko-fi page](https://ko-fi.com/essentialsx).

If you can't make a donation, don't worry! There are lots of other ways to contribute:

### Contributing directly to Essence

* Are you a developer? We're always happy to receive bug fixes and feature additions as pull requests.
* Do you speak multiple languages? If so, we always welcome contributions to our community translations.
  [Crowdin project](https://crowdin.com/project/essentialsx-official).

See [CONTRIBUTING.md](https://github.com/Essence/Essence/blob/2.x/CONTRIBUTING.md) to find out more.

### Providing support to other users

* Do you run a server? Take a look at our
  ["help wanted"](https://github.com/Essence/Essence/issues?q=is%3Aissue+is%3Aopen+sort%3Aupdated-desc+label%3A%22help+wanted%22)
  and ["bug: unconfirmed"](https://github.com/Essence/Essence/issues?q=is%3Aissue+is%3Aopen+sort%3Aupdated-desc+label%3A%22bug%3A+unconfirmed%22)
  issues, where you can find issues that need extra testing and investigation.
* Do you want to help others set up Essence? You can contribute to the
  [Essence docs](https://github.com/Essence/wiki). You can also join the
  [MOSS Discord community](https://discord.gg/casfFyh) and provide direct community support to other Essence users.
