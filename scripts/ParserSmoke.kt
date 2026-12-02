import com.hydra.assistant.*
fun main() {
    val cases = listOf(
        Triple("Hey Assistant", false, Heard.Wake),
        Triple("Hey Assistant, activate code A", false, Heard.Execute(Command(listOf(Code.A), true))),
        Triple("hey assistant active code b and code c", false, Heard.Execute(Command(listOf(Code.B, Code.C), true))),
        Triple("activate code bee", true, Heard.Execute(Command(listOf(Code.B), true))),
        Triple("hey assistant deactivate code see", false, Heard.Execute(Command(listOf(Code.C), false))),
        Triple("activate code b", false, Heard.Ignore),
        Triple("hey assistant activate code b and code d", false, Heard.Invalid),
        Triple("hey assistant deactivate code a", false, Heard.Invalid),
        Triple("hey assistant activate code a and c and b", false, Heard.Execute(Command(listOf(Code.B, Code.C, Code.A), true))),
        Triple("hey assistant activate code b and b", false, Heard.Execute(Command(listOf(Code.B), true))),
        Triple("hey assistant activate code b; rm -rf /", false, Heard.Invalid),
        Triple("hey assistant activate code b please", false, Heard.Invalid)
    )
    cases.forEachIndexed { i, (input, armed, expected) ->
        check(CommandParser.parse(input, armed) == expected) { "Case ${i + 1} failed: $input" }
        println("PASS ${i + 1}: $input")
    }
    println("${cases.size}/${cases.size} passed")
}
