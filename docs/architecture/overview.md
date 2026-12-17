# KV Cache-Aware LLM Router

## The problem

Before a language model writes the first word of a response, it has to read and process the entire prompt. This step is called prefill. For a short question it's quick, but if the prompt contains a 50-page contract, it's slow and expensive.

The result of that processing is kept in the memory of the server that did it, in a structure called the KV cache. If another request starting with the same contract reaches that same server, the server recognizes the beginning, skips the work it has already done and only processes what's new. If the request reaches a different server, that server has never seen the contract and has to process all 50 pages from scratch.

Companies don't run one model server, they run dozens or thousands. A regular load balancer knows nothing about KV caches, so it happily sends the second question about a contract to a server that has never seen it. The work was already done, it was sitting in memory on another machine, and it gets done again.

## What the project does

It's a service that sits between an application and the model servers. The application never talks to the model servers directly. It sends everything to the router, which looks exactly like an OpenAI API, and the router decides which server will answer.

To make that decision, it keeps two pieces of knowledge at all times:

1. **Who has read what.** For each server, which beginnings of prompts it has probably already processed.
2. **Who is busy.** For each server, how much work it's doing right now.

Every decision the router makes is a combination of those two things.

## How it works, step by step

Imagine three model servers, A, B and C. They all run the same model. The router has just started, so it believes all three caches are empty and it knows all three are idle.

### First request: nobody has seen the contract

Ana uploads a 50-page contract in her company's app and asks: "What is the deadline?"

1. The app builds a prompt with the contract first and Ana's question at the end, and sends it to the router.
2. The router splits the prompt into small blocks, from beginning to end, and computes a fingerprint for each one. Each fingerprint also depends on everything that came before it, so two prompts only share fingerprints for as long as their beginnings are identical.
3. The router looks up those fingerprints in its index and asks: "Has any server seen this beginning?" The answer is no, for all three.
4. Since there's no cache advantage anywhere, the decision comes down to load. All three are idle, so any of them is a good choice. The router picks B.
5. Before forwarding, the router records that B now has a large prefill to do. This matters, because if another request arrives one millisecond later, the router must already know that B is no longer idle.
6. The router forwards the request to B.
7. B has never seen this contract, so it processes all 50 pages. This is the slow part.
8. B finishes reading and produces the first word of the answer. The router passes that word to the app immediately, without waiting for the rest.
9. That first word also tells the router two things. The prefill is over, so B's load goes down from "reading a huge prompt" to "writing an answer". And B now has this contract in its KV cache, so the router writes in its index: "B knows these fingerprints".
10. B keeps generating, word by word, and the router keeps relaying each one. Ana sees the answer being typed on her screen.
11. The answer ends. The router marks that B has finished this request and is idle again.

At the end of this, B is free, and the router remembers that B knows the contract.

### Second request: somebody has seen it

A minute later, Ana asks: "And what is the penalty for late payment?"

1. The app sends a new prompt: the same 50-page contract, the previous question and answer, and the new question at the end.
2. The router splits it into blocks and computes the fingerprints, exactly as before.
3. It looks them up in the index. This time there's a match: the fingerprints for the whole contract are identical to ones recorded for B. Only the last part of the prompt is new.
4. The router estimates the cost of each option. On A, the full contract would have to be processed. On C, the full contract would have to be processed. On B, only the last few lines would.
5. It checks the load. B is idle, so there's nothing counting against it.
6. B is clearly the cheapest, and the request goes to B.
7. B recognizes the beginning of the prompt, reuses its KV cache and processes only the new part.
8. The first word comes back in a fraction of the time the first request took. This difference is the entire point of the project.
9. The answer is streamed to Ana, and the router extends what it knows: B now also has the continuation of this conversation.

### A spike: the best server is too busy

The contract is shared in a company-wide channel, and 40 people start asking questions about it within a few seconds.

1. The first few requests arrive. They all start with the contract, the index says B knows it, and B has room, so they go to B.
2. With each one, the router increases its count of how much work B has in progress.
3. More requests arrive. B still has the cache advantage, but it now has a lot of work in front of it. A new request sent there would have to share the machine with all of that, or wait for a slot.
4. For the next request, the router compares the two costs again. Option one: send it to B, skip the reading, but wait behind everything B is doing. Option two: send it to A, read the contract from scratch, but start right now.
5. At some point option two becomes cheaper. The router sends that request to A, even though A has never seen the contract.
6. A pays the price of reading the contract once. When it produces its first word, the router records: "A knows this contract too".
7. From now on there are two servers with the cache advantage, and new requests about the contract are split between A and B according to who is less busy.
8. If the spike keeps growing, the same thing happens with C. Popular content spreads to more servers on its own, in proportion to how popular it is. Nobody configured this, it falls out of the cost comparison.
9. If all three fill up, new requests wait in a short queue. If the wait would be too long, the router answers right away that it's at capacity and tells the app when to try again, which is better than letting a user stare at a spinner and then get a timeout.

### A failure: a server goes down

While all this is happening, C crashes.

1. A request to C fails, or C stops answering the router's periodic health checks. The router marks C as suspect and prefers the other servers.
2. The failures continue, so the router marks C as down and stops sending it anything.
3. The router also discards everything it believed C had in cache. A crashed process loses its memory, so that knowledge is now false.
4. If a request had been sent to C and C died before producing any words, the router sends that request to A or B instead. The user just sees a slightly slower answer.
5. If C died in the middle of an answer, part of the text is already on the user's screen. The router can't swap servers invisibly at that point, so it ends the stream with a clear error and lets the app decide what to do.
6. Some time later, C comes back up and starts passing health checks. The router lets a small amount of traffic through to confirm it's really fine.
7. Once those requests succeed, C is a full member again. It's treated as a server with an empty cache, and it gradually learns new prompts like the others did.

### A cancellation: the user gives up

Ana asks for a full summary of the contract, sees the answer going in the wrong direction and clicks "stop".

1. The app closes its connection with the router.
2. The router notices and immediately closes its own connection with B, so B stops generating text nobody will read.
3. The router releases the load it had recorded for that request, so B is correctly considered less busy for the next decision.

### When the router is wrong

The router never looks inside the servers' memory. It infers what each one has cached from what it has sent them. So sometimes it's wrong: it believes B still has the contract, but B needed the space and evicted it an hour ago.

1. The request goes to B as usual.
2. B doesn't find the contract in its cache, so it processes it from scratch.
3. The answer is exactly as correct as it would have been otherwise. It just takes longer to start.

This is an important property of the design: a wrong guess costs time and nothing else. Old entries also expire from the router's index, which keeps its beliefs reasonably close to reality.

## How we know it works

The same set of requests is run several times against the same three servers, changing only how the router decides:

1. **Round-robin** sends requests to A, B, C, A, B, C. It ignores both cache and load, so contracts are reread all the time and everything is slow. This is the baseline.
2. **Least busy** looks only at load. Work is well distributed, but the cache is still wasted.
3. **Cache only** looks only at who has read the prompt. It's very fast at first, until a popular contract sends everyone to B and B drowns while A and C sit idle.
4. **Cache plus load** is the full router. It reuses the cache when that's worth it and spreads out when it isn't.

A dashboard shows the difference live: how long users wait for the first word, what share of the prompts was reused from cache and how much work each server is doing.

## What it doesn't do

It doesn't train or modify models, move cache between servers, handle authentication or billing, or provide a chat interface. The project does one thing, deciding where each request goes, and does it very well.
