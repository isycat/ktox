root {
    scripts {
    }
    snippets {
        snippet("hello_hud") {
            Label(id = "idhere", classes = "yay yayyy", text = "Hello, world!")
        }
        (0..5).forEach {
            Panel(id = "idhere_p_$it") {
                Label(id = "idhere_l_$it", classes = "yay yayyy", text = "Hello, world! $it")
            }
        }
    }
}
