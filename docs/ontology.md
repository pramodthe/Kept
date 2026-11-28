# Kept Life Ontology v1

The context graph is only as good as its ontology: the agreed list of **what kinds of things exist** in a person's life, **how they can be related**, and **what each relationship means**. Kept's ontology is one Kotlin file, [`app/src/main/java/app/kept/graph/Ontology.kt`](../app/src/main/java/app/kept/graph/Ontology.kt), and everything that touches the graph reads from it.

```mermaid
flowchart LR
  O[Ontology.kt<br/>classes · relationships · domain/range ·<br/>symmetry · inverses · cardinality ·<br/>qualifiers · evidence wording]
  O --> DDL[Relationship checks<br/>domain and range per predicate]
  O --> VAL[Validator<br/>vocabulary · synonyms · inverse swaps ·<br/>range inference]
  O --> RULES[RelationRules<br/>evidence + domain/range checks]
  O --> Q[Graph queries<br/>labels · edge types]
  O --> B[B10 benchmark<br/>symmetric matching]
  O -. unit test keeps in step .-> P[extract.v4 prompt]
```

## Why a curated ontology, not a generated one

Kept's domain is fixed and small: one person's life. Tools that *generate* ontologies, like [Neo4j Labs' create-context-graph](https://github.com/neo4j-labs/create-context-graph) or [NVIDIA's auto-ontology](https://github.com/NVIDIA/auto-ontology), solve a different problem: unknown or enterprise domains, cloud LLMs and server databases. Kept borrows two ideas from them and keeps the ontology hand-curated and on-device:

- **POLE+O class layer.** create-context-graph's base is Person, Object, Location, Event, Organization. Kept's classes specialise it: Event becomes the `Fact` classes, and Object splits into Project, HealthItem, Topic and Thing.
- **Validate the ontology against real questions, and fold corrections back in** (auto-ontology). The B10 benchmark questions test it, and user corrections become `source = user` edges.

## Classes (node tables)

| Class | Room type | Superclass | Standard | Meaning |
|---|---|---|---|---|
| `Person` | person | Agent | schema:Person, foaf:Person | A human being. The writer is the `Person` with `self = true` ("You"). |
| `Organization` | org | Agent | schema:Organization | A company, shop, clinic, school or team. |
| `Place` | place | — | schema:Place | A city, area, venue or address. |
| `Project` | project | — | schema:Project | A piece of work or personal endeavour. |
| `HealthItem` | health | — | schema:MedicalEntity | A condition, medication or treatment. |
| `Topic` | topic | — | schema:DefinedTerm | A recurring subject. |
| `Thing` | thing | — | schema:Thing | A named object, document or item. |
| `Fact` | — | — | see below | A reified, dated statement with a quote, a confidence and a source. |
| `Note` | — | — | prov:Entity | The source text. |

**Fact classes:** Event (schema:Event), Decision (schema:ChooseAction), Commitment (schema:PlanAction), Instruction (schema:HowTo), Feeling, Observation, Purchase (schema:BuyAction).

## Relationships (one rel table each)

| Predicate | Domain → Range | Properties | Standard |
|---|---|---|---|
| `family_of` | Person → Person | qualified (mother, sister, aunt…) | schema:relatedTo / parent / sibling / spouse |
| `partner_of` | Person → Person | symmetric, functional | schema:spouse |
| `ex_partner_of` | Person → Person | symmetric | — |
| `friend_of` | Person → Person | symmetric | foaf:knows |
| `colleague_of` | Person → Person | symmetric | schema:colleague |
| `manages` | Person → Person | inverse: reports_to, managed_by | schema:employee (inverse) |
| `works_at` | Person → Organization, Project, Thing, Place | functional | schema:worksFor |
| `client_of` | Organization, Person → Person | — | schema:customer (inverse) |
| `lives_in` | Person → Place, Thing | functional | schema:homeLocation |
| `owns` | Agent → Thing, Place, Organization, Project | — | schema:owns |
| `located_in` | Organization, Place, Thing → Place | — | schema:containedInPlace |
| `part_of` | Organization, Project, Thing, Place → Organization, Project, Thing | — | schema:isPartOf |

- **Functional** means one *current* value per subject. A new `lives_in` supersedes the old one: the old edge's `valid_to` is set (OWL-Time interval semantics, task 40).
- **Symmetric** predicates are stored once and matched in both directions.
- **Inverse synonyms** (e.g. "reports_to") are stored as the canonical predicate with subject and object swapped.
- **Qualifier values** for `family_of` are a closed table. Informal forms map onto them: mum → mother, gran → grandmother.

Every edge carries `qualifier, valid_from, valid_to, quote, note_id, confidence, source` (provenance, PROV-O style). `source` is one of `model` (proposed by Gemini Nano and verified by code), `rule` (deterministic pattern) or `user`.

**Fact participation:** `INVOLVES(Fact → any class, role)`. The role comes from the entity's class: `at` for a Place, `for` for a Project, otherwise `about`.

**Decision traces:** `LINK(Fact → Fact, kind)` with kind ∈ `because`, `led_to`, `fulfils`, `supersedes`, `contradicts`.

## The database enforces it

The schema is **generated** from the ontology (`Ontology.ddl()`). Each relationship table lists exactly the `FROM … TO …` pairs allowed by domain × range:

```cypher
CREATE NODE TABLE Person(id INT64 PRIMARY KEY, name STRING, aliases STRING, relationship STRING, first_seen DATE, last_seen DATE, self BOOLEAN);
CREATE REL TABLE WORKS_AT(FROM Person TO Organization, FROM Person TO Project, FROM Person TO Thing, FROM Person TO Place,
                          qualifier STRING, valid_from DATE, valid_to DATE, quote STRING, note_id INT64, confidence STRING, source STRING);
CREATE REL TABLE FRIEND_OF(FROM Person TO Person, …);
```

On the reference phone, trying to store "Halcyon (an Organization) is a friend of a Person" was refused by the graph database Kept used at the time (LadybugDB, since removed; the Validator now makes the same check):

```
Binder exception: Query node a violates schema. Expected labels are Person.
```

## Checks applied to what Gemini Nano proposes

1. **Vocabulary:** the predicate, or one of its synonyms or inverses, must be in the ontology.
2. **Grounding:** the quote must be found in the note (the same check facts get).
3. **Evidence wording:** the quote must contain the predicate's cue words. "friend_of" needs friend, mate…
4. **Domain and range:** endpoint classes must fit. An unknown endpoint gets its class from the range (rdfs:range entailment): the object of `works_at` becomes an Organization.
5. **First person:** an edge to "You" needs first-person wording ("my friend", not "her friend").
6. **Stop-list:** "all my friends" or "the team" is not an entity.

Measured effect on B10.1, against 23 gold relationships in the Maya corpus (`bench/results/context-graph/summary.md`):
- **Precision** went from 6.5% (Nano alone) to **93.3%**.
- **Recall** went from 17.4% to **60.9%**.

## Example queries

```cypher
// Who is Daniel's sister?
MATCH (s:Person)-[r:FAMILY_OF]->(:Person {name:'Daniel'}) WHERE r.qualifier = 'sister' RETURN s.name;
// Who do I know at Halcyon?
MATCH (p:Person)-[:WORKS_AT]->(:Organization {name:'Halcyon'}) WHERE p.self = false RETURN p.name;
// Where does Aunt Carol live now?
MATCH (:Person {name:'Aunt Carol'})-[r:LIVES_IN]->(pl) WHERE r.valid_to IS NULL RETURN pl.name;
// How is Tom connected to Rosa? (typed edges + shared facts)
MATCH p = (a:Person {name:'Tom'})-[:FAMILY_OF|FRIEND_OF|COLLEAGUE_OF|MANAGES|INVOLVES* SHORTEST 1..10]-(b:Person {name:'Rosa'}) RETURN p;
```

On the phone this returns: `Tom -[colleague_of]- You -[friend_of]- Priya -[friend_of]- Daniel -[family_of]- Rosa` in about 30 ms.

## Changing the ontology

1. Edit `Ontology.kt`, and bump `Ontology.VERSION`.
2. Run the unit tests. `OntologyTest` fails if the extraction prompt and the ontology disagree.
3. Start the app. The graph is a projection of Room, so a new ontology version rebuilds it (46 notes take about 2 s, and nothing is lost).
4. If the prompt changed, bump `Prompts.EXTRACT_VERSION`. The pipeline re-extracts notes in the foreground.
5. Re-run B10.1 (`--es spike b10`) and record the result.
