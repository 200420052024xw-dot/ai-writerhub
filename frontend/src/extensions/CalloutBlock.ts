import { Node, mergeAttributes } from "@tiptap/core";

declare module "@tiptap/core" {
  interface Commands<ReturnType> {
    callout: {
      setCallout: () => ReturnType;
    };
  }
}

export const CalloutBlock = Node.create({
  name: "callout",

  group: "block",

  content: "(paragraph|heading|bulletList|orderedList|blockquote|codeBlock|horizontalRule)+",

  defining: true,

  addAttributes() {
    return {
      emoji: {
        default: "\u{1F4A1}",
      },
    };
  },

  parseHTML() {
    return [
      {
        tag: 'div[data-type="callout"]',
      },
    ];
  },

  renderHTML({ HTMLAttributes }) {
    return [
      "div",
      mergeAttributes(HTMLAttributes, {
        "data-type": "callout",
        class: "callout-block",
      }),
      [
        "span",
        { class: "callout-emoji" },
        HTMLAttributes.emoji || "\u{1F4A1}",
      ],
      ["div", { class: "callout-content" }, 0],
    ];
  },

  addCommands() {
    return {
      setCallout:
        () =>
        ({ tr, state, dispatch, commands }) => {
          for (let depth = state.selection.$from.depth; depth > 0; depth -= 1) {
            const node = state.selection.$from.node(depth);
            const name = node.type.name;
            if (name === "callout") {
              const from = state.selection.$from.before(depth);
              const to = state.selection.$from.after(depth);
              tr.replaceWith(from, to, node.content);
              if (dispatch) dispatch(tr);
              return true;
            }
            if (name === "toggle") {
              return false;
            }
          }
          return commands.wrapIn(this.name);
        },
    };
  },
});
