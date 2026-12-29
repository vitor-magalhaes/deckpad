# 007: Finding the PC with a UDP broadcast

## Context
The tablet needed the PC's IP address, typed by hand. Home routers can give the PC a
different address at any time, and the tablet then stopped working until someone changed it.

## Decision
When the tablet cannot connect, it broadcasts a random number on UDP port 47800. The agent
answers with its port and a proof: an HMAC of the random number, its own address and its
port, with a key derived from the pairing code. The tablet only connects to an address
whose proof is correct, and remembers it.

The pairing code itself is not in these messages. The address is part of the proof, so another
device cannot pass on the answer of the real PC as its own. The key is derived with
PBKDF2 (20,000 rounds), because an 8-character code could otherwise be guessed offline from one answer.

mDNS was the alternative, but its Android 4.4 implementation is unreliable and it would add a
library to the agent.

## Consequences
- Only the pairing code has to be typed. The IP address is optional.
- A changed address is fixed by itself in a few seconds.
- It does not cross subnets or guest networks that isolate devices. The IP address can still be typed there.
- The firewall must allow the agent to receive UDP as well as TCP.
