# Security policy

## Reporting a vulnerability

Report a vulnerability in private, never in a public issue, pull request or discussion:
[report a vulnerability](https://github.com/thinkmorestupidless/ankka/security/advisories/new)
(the **Security** tab of this repository, then **Report a vulnerability**). The report is visible
only to you and the maintainers.

Say what you can of:

- the version (`ankka version`, or the image tag) and how the platform was installed;
- what an attacker needs to begin with: a deploy token, a service in the same project, network
  access to a port, nothing;
- what they gain;
- the steps, or a proof of concept.

A report in any state is better than none. If you are not sure it is a vulnerability, report it
this way and let us decide.

## What happens next

- An acknowledgement within three working days.
- Within ten working days, whether we take it as a vulnerability and what we intend to do.
- A fix in a new release, and a GitHub security advisory published with it that credits you unless
  you ask otherwise. A CVE is requested when the vulnerability warrants one.

Please keep the report private until the advisory is published, or until 90 days have passed since
you reported it, whichever comes first.

## Supported versions

ankka is before `1.0`. A fix is made on `main` and shipped in the next release; it is not
backported. The supported version is the most recent release on the
[releases page](https://github.com/thinkmorestupidless/ankka/releases), across every channel it
publishes to: the Maven Central artifacts, the language SDKs, the images, the CLI, the GitHub
Action and the template.

## In scope

Everything this repository ships: the runtime and SDKs, the control plane, the operator, the CLI,
the sidecar, the proxy, the console, the platform's manifests under `kustomization/`, the GitHub
Action and the project template.

Of particular interest: one project or organization reaching another's services, data or secrets;
a caller identified as someone it is not; a deploy token, client key or service secret disclosed or
used beyond what it grants; a service escaping what its descriptor declares.

## Out of scope

- The samples under `samples/`, which are demonstrations and are not hardened.
- What [limitations](docs/reference/limitations.md) already states the platform does not do.
- A vulnerability in a dependency that ankka does not make reachable. Report it to the dependency;
  tell us if ankka makes it worse.
- An installation someone else runs. Report that to whoever runs it.
