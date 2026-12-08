(ns dk.cst.dannet.bad-files
  "Bad input for whatever takes a change file from outside: the reader, the
  check, the load, the jobs of the repository and the browser's storage.

  A file comes from anyone, so none of these may make anything throw. Each
  has to end in an answer that says what is wrong. The tests of each place
  go through them all.")

(def not-change-files
  "Texts that aren't change files, by what each is."
  {"an empty text"         ""
   "only a comment"        ";; nothing"
   "a number"              "42"
   "nil"                   "nil"
   "words"                 "not a change file {"
   "bytes that aren't UTF-8, as they are decoded"
   "A��"
   "a vector of numbers"   "[1 2 3]"
   "one change, not in a vector"
   "{:add #{[:dn/word-1 :rdfs/label \"x\"]}}"
   "a base that isn't a vector"
   "{:base 5 :changes []}"
   "an unclosed vector"    "[{:add #{[:dn/word-1 :rdfs/label \"x\"]}}"
   "a tag that nothing reads"
   "[{:add #{[:dn/word-1 :rdfs/label #foo/bar 1]}}]"
   "a language string of a number"
   "[{:add #{[:dn/word-1 :rdfs/label #rdf/langstring 5]}}]"
   "a language string without a language"
   "[{:add #{[:dn/word-1 :rdfs/label #rdf/langstring [\"a\"]]}}]"
   "nesting deeper than the reader's stack"
   (apply str (repeat 400000 "["))})

(def malformed
  "Texts of change files with a change of the wrong form (see
  dk.cst.dannet.change/problems), by what is wrong."
  {"a number for the triples"   "[{:add 5}]"
   "a string for the triples"   "[{:add \"abc\"}]"
   "a map for the triples"      "[{:add {:a 1}}]"
   "a number for the patterns"
   "[{:where 5 :add #{[:dn/word-1 :rdfs/label \"x\"]}}]"
   "a number to unreference"    "[{:unreference 5}]"
   "numbers to unreference"     "[{:unreference #{1 2}}]"
   "an empty change"            "[{}]"
   "strings for the keys"       "[{\"add\" #{}}]"
   "a triple of numbers"        "[{:add #{[1 2 3]}}]"
   "a triple of two terms"      "[{:add #{[:dn/word-1 :rdfs/label]}}]"
   "a triple as a list"         "[{:add #{(:dn/word-1 :rdfs/label \"x\")}}]"
   "a set as an object"         "[{:add #{[:dn/word-1 :rdfs/label #{1}]}}]"
   "keywords without a prefix"  "[{:add #{[:a :b :c]}}]"
   "a prefix that DanNet doesn't have"
   "[{:add #{[:nope/x :rdfs/label \"x\"]}}]"
   "an object with such a prefix"
   "[{:add #{[:dn/word-1 :rdfs/seeAlso :nope/x]}}]"
   "a string that isn't an IRI as a subject"
   "[{:add #{[\"<not an iri>\" :rdfs/label \"x\"]}}]"
   "nil as an object"           "[{:add #{[:dn/word-1 :rdfs/label nil]}}]"
   "a plain symbol as an object"
   "[{:add #{[:dn/word-1 :rdfs/label foo]}}]"
   "a variable that no pattern binds"
   "[{:add #{[:dn/word-1 :rdfs/label ?x]}}]"
   "a blank node that nothing holds"
   "[{:add #{[_x :rdfs/label \"x\"]}}]"
   "a temporary ID of no kind"
   "[{:add #{[:dn/new-1 :rdfs/label \"x\"]}}]"
   "a temporary ID as an IRI in angle brackets"
   (str "[{:add #{[\"<https://wordnet.dk/dannet/data/new-synset-1>\""
        " :rdfs/label \"x\"]}}]")})

(def odd
  "Texts of change files whose changes have the right form, with values
  that the editor never writes itself, by what is odd."
  {"a boolean"            "[{:add #{[:dn/word-1 :dns/x true]}}]"
   "false"                "[{:add #{[:dn/word-1 :dns/x false]}}]"
   "a decimal number"     "[{:add #{[:dn/word-1 :dns/x 1.5]}}]"
   "a number past a long"
   "[{:add #{[:dn/word-1 :dns/x 99999999999999999999999999999999999999]}}]"
   "a ratio"              "[{:add #{[:dn/word-1 :dns/x 1/2]}}]"
   "a character"          "[{:add #{[:dn/word-1 :dns/x \\a]}}]"
   "a time"               "[{:add #{[:dn/word-1 :dns/x #inst \"2026-01-01\"]}}]"
   "an empty string"      "[{:add #{[:dn/word-1 :dns/x \"\"]}}]"
   "a language that isn't one"
   "[{:add #{[:dn/word-1 :dns/x #rdf/langstring [\"x\" \"zz-weird\"]]}}]"
   "a literal that doesn't fit its datatype"
   (str "[{:add #{[:dn/word-1 :dns/x #rdf/literal [\"abc\""
        " \"http://www.w3.org/2001/XMLSchema#integer\"]]}}]")
   "an IRI without a prefix as an object"
   "[{:add #{[:dn/word-1 :rdfs/seeAlso \"<https://example.org/y>\"]}}]"
   "one as a subject"
   "[{:add #{[\"<https://example.org/x>\" :rdfs/label \"x\"]}}]"
   "one as a property"
   "[{:add #{[:dn/word-1 \"<https://example.org/p>\" \"x\"]}}]"
   "one to unreference"
   "[{:unreference #{\"<https://example.org/x>\"}}]"
   "a resource outside the data of DanNet"
   "[{:add #{[:wn/noun :rdfs/comment \"x\"]}}]"
   "a temporary ID with a number past a long"
   (str "[{:add #{[:dn/new-synset-99999999999999999999 :rdf/type"
        " :ontolex/LexicalConcept]}}]")
   "triples in a vector"  "[{:add [[:dn/word-1 :dns/x \"x\"]]}]"
   "patterns in a set"
   (str "[{:where #{[:dn/word-1 :ontolex/canonicalForm ?f]}"
        " :add #{[?f :rdfs/label \"x\"]}}]")
   "nil for a key"
   "[{:add #{[:dn/word-1 :dns/x \"x\"]} :retract nil}]"
   "a long text"
   (str "[{:add #{[:dn/word-1 :dns/x \"" (apply str (repeat 100000 "x"))
        "\"]}}]")})
