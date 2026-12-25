# 1. Record architecture decisions

- Status: accepted
- Date: 2026-12-25

## Context

Important technical decisions need to be documented so that future contributors understand
why the project looks the way it does.

## Decision

We record architecture decisions as short Markdown files in `docs/adr/`, numbered
sequentially (`NNNN-title.md`), using the sections *Context*, *Decision* and *Consequences*.

## Consequences

Every significant decision (framework, data store, API style, deployment target, ...) gets an
ADR in the same pull request that introduces it. Superseded ADRs are kept and marked as such.
