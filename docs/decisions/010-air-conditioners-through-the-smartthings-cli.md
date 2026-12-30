# 010: Samsung air conditioners through the SmartThings CLI

## Context

The air conditioners are made by Samsung and are controlled with SmartThings, which only works through its cloud.
Personal access tokens last 24 hours, and creating an own OAuth app is reported to fail for personal accounts.

## Decision

- The agent runs the official SmartThings CLI. The CLI does the login in the browser and renews it by itself.
- The agent never reads the credentials of the account.
- Calls run one at a time, because the renewal code of the login works only once.
- State is read every 30 seconds, and only while a tablet is connected.
- The agent checks the connection first: without internet the CLI would open a login page for nothing.
- Commands are never queued for later: they are refused while a login is pending.

## Consequences

- Node.js and an internet connection are needed. Changes made elsewhere take up to 30 seconds to appear.
- If nobody logs in, the agent waits an hour before it lets the CLI ask again.
