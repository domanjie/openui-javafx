# openui-javafx

OpenUI Lang renderer for JavaFX. Reads OpenUI Lang as it streams and draws native JavaFX controls.

Burn The Chat, Renderer track.
Demo video: [https://www.youtube.com/watch?v=uwARNZdUzDM]

## Status

OpenUI Lang 1.0, official fixtures in `spec/fixtures/1.0`.

| Suite | Passed | Skipped |
|---|---|---|
| Reader, 59 cases | 53 | 6 |
| Click scripts, 12 cases | 9 | 3 |

Skipped: 5 edit-merge cases, 1 form-validation case, 3 cases that need Query/Mutation tools.

## Supported

- Components: Stack, Card, Text, Tag, Metric, Button, Form, Input, Select, SelectItem, Table, Col
- Functions: @Upper, @Lower, @Count, @Sort, @Filter
- Actions: @Set, @Reset, @ToAssistant, @OpenUrl, custom actions from the library
- State: $variables, two-way Input and Select binding, per-Form field state
- Streaming: every prefix of the text renders. Unchanged controls are reused, so typed text and focus survive.

Not supported: edit merging, form validation rules, Query/Mutation tool calls, @Sum @Avg @Min @Max @Round @Abs @Floor @Ceil @First @Last @Each.

## Requirements

- JDK 17 or newer
- Maven 3.6 or newer
- Internet on first build

## Run the demo

    git clone git@github.com:domanjie/openui-javafx.git
    cd openui-javafx
    mvn compile javafx:run

The window replays a built-in example. No key needed.

Live AI through OpenUI Cloud:

1. Create a key at https://console.thesys.dev/keys
2. Set it in the terminal that runs Maven.

        export THESYS_API_KEY=your-key
        $env:THESYS_API_KEY="your-key"       # PowerShell

3. Optional model. Default is `google/gemini-3.6-flash-free`.

        export OPENUI_MODEL=author/model-slug

4. `mvn compile javafx:run`, type a request, press Generate.

## Use in your project

    mvn install

    <dependency>
      <groupId>openui</groupId>
      <artifactId>openui-javafx</artifactId>
      <version>0.1.0</version>
    </dependency>

    JsonNode library = new ObjectMapper().readTree(libraryJson);
    Session session = new Session(library);
    Renderer renderer = new Renderer(session::run, session::type, session::typeField);

    session.onChange(() ->
        scroll.setContent(renderer.sync(scroll.getContent(), session.tree(), session.state())));
    session.onAppRequest(request -> { /* send to the AI, open a URL, ... */ });

    session.setSource(textSoFar);   // call again with the longer text as it streams

`libraryJson` is the component library description. A copy is in `src/main/resources/library.json`.

## Tests

    git clone https://github.com/thesysdev/openui.git ../openui
    mvn compile exec:java "-Dexec.mainClass=openui.test.Conformance" "-Dexec.args=../openui/spec/fixtures/1.0"
    mvn compile exec:java "-Dexec.mainClass=openui.test.Interactions" "-Dexec.args=../openui/spec/fixtures/1.0"

## Layout

- `openui.lang`: Lexer, Parser, Evaluator, Functions, Ops, Session. No JavaFX.
- `openui.fx`: Renderer, TitleBar, Demo, Ai, Conversation.
- `openui.test`: Conformance, Interactions.

## Credits

Fixtures and `library.json` from https://github.com/thesysdev/openui (MIT).

## License

MIT

Omanjie Dominic
domanjie@gmail.com
