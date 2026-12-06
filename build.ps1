param(
    [Parameter(ValueFromRemainingArguments=$true)]
    [string[]]$MvnArgs = @('test')
)
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.11'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
Write-Host "Using JAVA_HOME=$env:JAVA_HOME" -ForegroundColor Cyan
& mvn @MvnArgs
exit $LASTEXITCODE
